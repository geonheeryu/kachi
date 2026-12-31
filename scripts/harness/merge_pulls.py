#!/usr/bin/env python3
"""자동 병합의 대상인 PR을 다시 판정해 병합하고, 병합마다 Slack으로 알리고 PR 코멘트에 적는다.

조건은 docs/자동병합.md에 있고 판정은 merge_policy.py가 한다.
판정한 head 커밋과 판정한 제목·본문으로만 병합한다. 판정한 뒤에 push한 커밋이나 고친 제목은 병합되지 않는다.
병합하는 사이에 `main`이 바뀔 수 있어, 병합한 커밋을 그 부모와 다시 비교하고 종류에 들지 않는 변경이 있으면 Slack에 적는다.

Usage: python3 scripts/harness/merge_pulls.py --repo O/R [--root PATH] [--policy PATH] [--rules PATH] PR [PR ...]
환경 변수: GH_TOKEN 읽기와 코멘트, MERGE_TOKEN 병합하는 GitHub App의 토큰, SLACK_WEBHOOK_URL 알림을 받을 주소
exit 0 대상을 모두 병합하고 알림, 1 병합·비교·알림·코멘트 가운데 실패한 것이 있음, 2 정책이나 환경 변수를 읽지 못함
"""
from __future__ import annotations

import argparse
import contextlib
import json
import os
import sys
import time
import urllib.request
from http.client import HTTPException
from pathlib import Path

import adr_archive
import github_api
import merge_policy
import merge_report
import pr_risk
import wording_only
from _utils import git
from review_bot.text import log_line, plain

TITLE_MAX = 200
SLACK_TIMEOUT_SECONDS = 10
# 병합 요청이 실패한 뒤 PR을 다시 읽기까지 기다리는 시간
RECHECK_DELAYS_SECONDS = (2, 8)


def merged_by_app(repo: str, pull: dict) -> str | None:
    """App이 판정한 head로 병합한 커밋. 병합되지 않았거나 사용자가 병합했으면 None이다."""
    now = json.loads(github_api.gh(f"repos/{repo}/pulls/{pull['number']}"))
    if now["merged"] and now["merged_by"]["type"] == "Bot" and now["head"]["sha"] == pull["head"]["sha"]:
        return now["merge_commit_sha"]
    return None


def merge(repo: str, pull: dict, token: str) -> str:
    """squash로 병합한 커밋. GitHub이 병합하고도 오류로 응답할 수 있어, 실패하면 PR을 다시 읽어 확인한다."""
    try:
        return request_merge(repo, pull, token)
    except merge_policy.UNREADABLE:
        for delay in RECHECK_DELAYS_SECONDS:
            time.sleep(delay)
            with contextlib.suppress(*merge_policy.UNREADABLE):
                if commit := merged_by_app(repo, pull):
                    return commit
        raise


def request_merge(repo: str, pull: dict, token: str) -> str:
    request = {
        "merge_method": "squash", "sha": pull["head"]["sha"],
        "commit_title": f"{pull['title']} (#{pull['number']})", "commit_message": pull["body"] or "",
    }
    path = f"repos/{repo}/pulls/{pull['number']}/merge"
    return json.loads(github_api.gh(path, "-X", "PUT", "--input", "-", stdin=json.dumps(request), token=token))["sha"]


def changed_code(root: Path, repo: str, commit: str) -> int:
    """병합한 커밋에서 주석과 테스트 이름 말고도 바뀐 파일 수."""
    parent = fetch_parent(root, repo, commit)
    return sum(not verdict.same for verdict in wording_only.judge(root, parent, commit))


def archive_reasons(root: Path, repo: str, commit: str, docs: tuple[str, ...]) -> list[str] | None:
    """병합한 커밋이 이관의 조건을 어긴 사유를 모은다(지운 ADR이 없으면 None)."""
    archiving = adr_archive.find(root, fetch_parent(root, repo, commit), commit)
    return adr_archive.commit_reasons(root, archiving, docs) if archiving else None


def fetch_parent(root: Path, repo: str, commit: str) -> str:
    parent = json.loads(github_api.gh(f"repos/{repo}/commits/{commit}"))["parents"][0]["sha"]
    git("fetch", "--quiet", "--no-tags", "origin", parent, commit, cwd=root)
    return parent


def comparison(root: Path, repo: str, commit: str, docs: tuple[str, ...]) -> tuple[bool, str]:
    try:
        changed = changed_code(root, repo, commit)
        broken = archive_reasons(root, repo, commit, docs) if changed else None
    except merge_policy.UNREADABLE:
        return False, "병합한 커밋을 다시 비교하지 못함. 직접 확인해야 함"
    if broken is not None:
        return not broken, f"이관의 조건을 벗어남({', '.join(broken)}). 직접 확인해야 함" if broken else "끝난 ADR을 옮긴 변경만 있음"
    if changed:
        return False, f"주석과 테스트 이름 말고도 바뀐 파일이 {changed}개 있음. 직접 확인해야 함"
    return True, "주석과 테스트 이름만 바뀜"


def slack_text(repo: str, pull: dict, commit: str, result: str) -> str:
    title = plain(pull["title"], TITLE_MAX).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    return "\n".join([
        f"PR #{pull['number']}을 자동으로 병합함: {title}",
        f"{result} (커밋 {commit[:7]})",
        f"https://github.com/{repo}/pull/{pull['number']}",
    ])


def notify(url: str, text: str) -> bool:
    try:
        request = urllib.request.Request(url, json.dumps({"text": text}).encode("utf-8"), {"Content-Type": "application/json"})
        with urllib.request.urlopen(request, timeout=SLACK_TIMEOUT_SECONDS):
            return True
    except (OSError, ValueError, HTTPException) as exc:
        # 예외의 글에는 주소가 들어 있을 수 있다
        print(f"Slack 알림을 보내지 못함: {type(exc).__name__}", file=sys.stderr)
        return False


def compare_and_notify(root: Path, repo: str, pull: dict, commit: str, slack_url: str, docs: tuple[str, ...]) -> tuple[bool, str]:
    """병합한 커밋을 비교해 Slack으로 알리고 PR 코멘트에 적는다."""
    same, result = comparison(root, repo, commit, docs)
    sent = notify(slack_url, slack_text(repo, pull, commit, result))
    merge_report.write_comment(repo, pull["number"], merge_report.render_merged(commit, result, sent))
    return same and sent, f"병합함 {commit[:7]} / {result} / {merge_report.slack_result(sent)}"


def process(root: Path, repo: str, number: int, policy: merge_policy.Policy, rules: list[dict], token: str, slack_url: str) -> tuple[bool, str]:
    judged = merge_policy.judge_open(root, repo, number, rules, policy.docs)
    if judged is None:
        return True, "이미 닫힘"
    pull, judgement = judged
    decision = merge_policy.decide(policy.modes[judgement.kind], judgement.reasons)
    if decision != "merge":
        return True, " / ".join([f"병합하지 않음({decision})", *judgement.reasons])
    return compare_and_notify(root, repo, pull, merge(repo, pull, token), slack_url, policy.docs)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--repo", required=True)
    parser.add_argument("--root", type=Path, default=Path.cwd())
    parser.add_argument("--policy", type=Path, default=merge_policy.AGENTS_DIR / "merge-policy.json")
    parser.add_argument("--rules", type=Path, default=merge_policy.AGENTS_DIR / "pr-risk-rules.json")
    parser.add_argument("pulls", type=int, nargs="+")
    args = parser.parse_args(argv)
    token, slack_url = os.environ.get("MERGE_TOKEN"), os.environ.get("SLACK_WEBHOOK_URL")
    if not token or not slack_url:
        print("MERGE_TOKEN과 SLACK_WEBHOOK_URL이 있어야 한다", file=sys.stderr)
        return 2
    try:
        policy, rules = merge_policy.load_policy(args.policy), pr_risk.load_rules(args.rules)["rules"]
    except merge_policy.UNREADABLE as exc:
        print(f"정책을 읽지 못함: {exc}", file=sys.stderr)
        return 2
    failed = False
    for number in args.pulls:
        try:
            succeeded, result = process(args.root, args.repo, number, policy, rules, token, slack_url)
        except merge_policy.UNREADABLE as exc:
            succeeded, result = False, f"병합하거나 코멘트를 쓰지 못함: {exc}"
        failed = failed or not succeeded
        print(log_line(plain(f"PR #{number}: {result}", merge_report.MESSAGE_MAX)))
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
