#!/usr/bin/env python3
"""주석과 테스트 이름만 바꾼 열린 PR에 자동 병합의 판정 코멘트를 쓴다. 병합하지 않는다.

조건은 docs/자동병합.md에 있고 판정은 merge_policy.py가 한다.
코드를 바꾼 PR, draft, base가 `main`이 아닌 PR, 다른 계정이나 fork의 PR에는 코멘트를 새로 달지 않는다. 앞서 단 코멘트가 있으면 사용자가 병합하는 것으로 고친다.
코멘트는 PR마다 하나이고, 판정이나 head 커밋이 바뀔 때만 고친다.

Usage: python3 scripts/harness/merge_report.py --repo O/R [--root PATH] [--policy PATH] [--rules PATH]
exit 0 모두 판정함, 1 판정하거나 코멘트를 쓰지 못한 PR이 있음, 2 정책이나 PR 목록을 읽지 못함
"""
from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

import github_api
import merge_policy
import pr_risk
from review_bot.text import log_line, plain

MARKER = "<!-- merge-policy -->"
MESSAGE_MAX = 300
HEADLINES = {
    "merge": "### 자동 병합: 대상",
    "observe": "### 자동 병합: 조건을 채움",
    "user": "### 자동 병합: 사용자가 병합",
}


def open_pulls(repo: str) -> list[int]:
    return merge_policy.lines(f"repos/{repo}/pulls?state=open&per_page=100", ".[] | .number")


def render(decision: str, head: str, reasons: list[str]) -> str:
    lines = [MARKER, HEADLINES[decision], f"판정 커밋 {head[:7]} · 조건은 `docs/자동병합.md`에 있다.", ""]
    if decision == "observe":
        lines.append("주석과 테스트 이름만 바꾼 PR이고 조건을 모두 채웠다. 자동 병합을 켜지 않아 사용자가 병합한다.")
    elif decision == "merge":
        lines.append("주석과 테스트 이름만 바꾼 PR이고 조건을 모두 채웠다.")
    elif reasons:
        lines += ["채우지 못한 조건:"] + [f"- {reason}" for reason in reasons]
    else:
        lines.append("주석과 테스트 이름만 바꾼 PR이고 조건을 모두 채웠지만, 자동 병합의 종류가 꺼져 있다.")
    return "\n".join(lines) + "\n"


def own_comment(comments: list[dict]) -> dict | None:
    """워크플로 계정이 쓴 판정 코멘트. 다른 계정이 표지를 흉내 낸 코멘트는 무시한다."""
    mine = [comment for comment in comments if comment["user"]["login"] == github_api.BOT_LOGIN and (comment["body"] or "").startswith(MARKER)]
    return mine[-1] if mine else None


def report(repo: str, pull: dict, decision: str, judgement: merge_policy.Judgement) -> None:
    own = own_comment(github_api.issue_comments(repo, pull["number"]))
    body = render(decision, pull["head"]["sha"], judgement.reasons)
    if own is None and not judgement.rewords_only or own is not None and own["body"].strip() == body.strip():
        return
    path, method = (f"repos/{repo}/issues/comments/{own['id']}", "PATCH") if own else (f"repos/{repo}/issues/{pull['number']}/comments", "POST")
    github_api.gh(path, "-X", method, "--input", "-", stdin=json.dumps({"body": body}))


def judge_and_report(root: Path, repo: str, number: int, mode: str, rules: list[dict]) -> str:
    # PR보다 `main`을 먼저 읽어야, 그 사이에 병합된 PR을 "바뀐 파일이 없음"으로 판정하지 않는다
    main_sha = merge_policy.main_commit(repo)
    pull = json.loads(github_api.gh(f"repos/{repo}/pulls/{number}"))
    if pull["state"] != "open":
        return "이미 닫힘"
    judgement = merge_policy.judge(root, repo, pull, main_sha, rules)
    decision = merge_policy.decide(mode, judgement.reasons)
    report(repo, pull, decision, judgement)
    return " / ".join([decision, *judgement.reasons])


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--repo", required=True)
    parser.add_argument("--root", type=Path, default=Path.cwd())
    parser.add_argument("--policy", type=Path, default=merge_policy.AGENTS_DIR / "merge-policy.json")
    parser.add_argument("--rules", type=Path, default=merge_policy.AGENTS_DIR / "pr-risk-rules.json")
    args = parser.parse_args(argv)
    try:
        mode, rules = merge_policy.load_mode(args.policy), pr_risk.load_rules(args.rules)["rules"]
        numbers = open_pulls(args.repo)
    except merge_policy.UNREADABLE as exc:
        print(f"정책이나 PR 목록을 읽지 못함: {exc}", file=sys.stderr)
        return 2
    failed = False
    for number in numbers:
        try:
            result = judge_and_report(args.root, args.repo, number, mode, rules)
        except merge_policy.UNREADABLE as exc:
            failed, result = True, f"판정하거나 코멘트를 쓰지 못함: {exc}"
        print(log_line(plain(f"PR #{number}: {result}", MESSAGE_MAX)))
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
