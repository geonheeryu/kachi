#!/usr/bin/env python3
"""PR을 사용자 없이 병합해도 되는지 판정한다. 병합하지 않고 결과만 출력한다.

종류와 종류마다의 상태(off, observe, active)는 .agents/merge-policy.json에 있다. 조건은 docs/자동병합.md에 있다.
지금 `main`과, 그 `main`에 PR의 head를 합친 결과의 파일 내용을 비교한다. 충돌하면 `main`과 head의 공통 조상을 head와 비교한다. 합친 결과는 저장소에 커밋 객체로만 만들고 브랜치는 바꾸지 않는다.
정책, 등급 규칙, 이 스크립트는 `main`의 것으로 돌린다. PR의 것으로 돌리면 PR이 자기 판정을 바꿀 수 있다.

Usage: python3 scripts/harness/merge_policy.py --repo O/R --pr N [--root PATH] [--policy PATH] [--rules PATH]
첫 줄은 decision=merge, decision=observe(병합할 조건을 채웠지만 종류가 observe이거나 환경 변수 LOOP_MERGE_HALT가 true), decision=user 가운데 하나다. 다음 두 줄은 판정한 커밋 head=와 main=이다. user면 사유를 한 줄에 하나씩 적는다.
exit 0 판정함, 2 판정하지 못함(API나 git 실패)
"""
from __future__ import annotations

import argparse
import json
import os
import re
import sys
from collections.abc import Callable
from dataclasses import dataclass
from pathlib import Path

import adr_archive
import github_api
import pr_risk
import wording_only
from _utils import HarnessError, git
from review_bot.stage1 import is_stage1_comment, last_round, stage1_lines
from review_bot.state import read_summary, shows_verdict

MODES = ("off", "observe", "active")
KIND = "kotlin-wording"
ARCHIVE = "adr-archive"
HALTED = "halted"
CHECKS = ("harness", "test", "e2e")
# 지적, 질문, 소명, 1단 미확인 커밋이 하나라도 있으면 판정 줄 뒤에 그 수가 붙는다
CLEAN_HEADLINE = "### 봇 판정: 통과"
SUMMARY_SECTION = "\n#### "
BASE_CHANGES = ("base_ref_changed", "automatic_base_change_succeeded")
SETTLED_REVIEWS = ("APPROVED", "DISMISSED")
NOTHING_TO_CONFIRM = "<!-- needs-confirmation -->\n확인 필요 없음"
# squash 커밋의 글은 PR의 제목과 본문이다. 이 표시가 들면 병합한 커밋의 CI가 돌지 않는다
SKIP_CI = re.compile(r"\[(?:skip ci|ci skip|no ci|skip actions|actions skip)\]|^skip-checks:\s*true", re.IGNORECASE | re.MULTILINE)
UNREADABLE = (HarnessError, RuntimeError, OSError, ValueError, KeyError, TypeError)
AGENTS_DIR = Path(__file__).resolve().parents[2] / ".agents"


@dataclass(frozen=True)
class Judgement:
    """PR 하나의 판정. 사유가 없으면 종류 kind의 조건을 모두 채웠다."""

    reasons: list[str]
    rewords_only: bool
    """바뀐 파일이 모두 주석과 테스트 이름만 바뀌었는지. 파일을 비교하지 않은 PR은 False다."""
    kind: str = KIND


@dataclass(frozen=True)
class Policy:
    modes: dict[str, str]
    docs: tuple[str, ...]
    """이관 PR이 함께 바꿀 수 있는 문서의 경로."""


def load_kinds(path: Path) -> dict[str, dict]:
    kinds = json.loads(path.read_text(encoding="utf-8"))["kinds"]
    if [kind["id"] for kind in kinds] not in ([KIND], [KIND, ARCHIVE]) or any(kind["mode"] not in MODES for kind in kinds):
        raise ValueError(f"정책 파일의 종류는 {KIND}, {ARCHIVE} 순서이고 상태는 {', '.join(MODES)} 가운데 하나다")
    return {kind["id"]: kind for kind in kinds}


def load_mode(path: Path, kind: str = KIND) -> str:
    return load_kinds(path).get(kind, {"mode": "off"})["mode"]


def current_mode(path: Path, kind: str = KIND) -> str:
    """종류의 상태. active인 종류를 저장소 변수 LOOP_MERGE_HALT로 중지했으면 HALTED다.

    워크플로가 변수를 같은 이름의 환경 변수로 넘긴다.
    """
    mode = load_mode(path, kind)
    return HALTED if mode == "active" and os.environ.get("LOOP_MERGE_HALT") == "true" else mode


def load_policy(path: Path) -> Policy:
    docs = load_kinds(path).get(ARCHIVE, {"docs": []})["docs"]
    return Policy({kind: current_mode(path, kind) for kind in (KIND, ARCHIVE)}, tuple(docs))


def decide(mode: str, reasons: list[str]) -> str:
    if reasons or mode == "off":
        return "user"
    return "merge" if mode == "active" else "observe"


def merged_commit(root: Path, main: str, head: str) -> str | None:
    """지금 `main`에 head를 합친 결과의 커밋. 충돌하면 None이다.

    GitHub이 만든 refs/pull/N/merge는 `main`이 움직인 뒤에도 옛 `main`과 합친 것일 수 있어 쓰지 않는다.
    """
    git("fetch", "--quiet", "--no-tags", "origin", main, head, cwd=root)
    merged = git("merge-tree", "--write-tree", "--no-messages", main, head, cwd=root, check=False)
    if merged.returncode == 1:
        return None
    if merged.returncode != 0:
        raise HarnessError(f"git merge-tree 실패({merged.returncode}): {merged.stderr.strip()}")
    identity = ("-c", "user.name=merge-policy", "-c", "user.email=merge-policy@localhost")
    return git(*identity, "commit-tree", merged.stdout.strip(), "-p", main, "-p", head, "-m", "merge", cwd=root).stdout.strip()


def pull_reasons(repo: str, info: dict) -> list[str]:
    """파일을 비교하지 않고 사용자에게 맡길 PR."""
    owner = repo.split("/")[0]
    checks = [
        (info["state"] != "open" or info["draft"], "열린 ready PR이 아님"),
        (info["base"]["ref"] != "main", "base가 main이 아님"),
        ((info["head"]["repo"] or {}).get("full_name") != repo or info["user"]["login"] != owner, "저장소 소유자가 이 저장소의 브랜치로 연 PR이 아님"),
    ]
    return [reason for failed, reason in checks if failed]


def text_reasons(info: dict) -> list[str]:
    skips = SKIP_CI.search(f"{info['title']}\n\n{info['body'] or ''}")
    return ["제목이나 본문에 CI를 건너뛰는 표시가 있음"] if skips else []


def file_reasons(verdicts: list[wording_only.Verdict], rules: list[dict]) -> list[str]:
    """종류에 들지 않는 파일. 아키텍처 테스트처럼 변경을 판정하는 파일은 주석만 바뀌어도 들지 않는다."""
    if not verdicts:
        return ["바뀐 파일이 없음"]
    changed = sum(not verdict.same for verdict in verdicts)
    guarded = sum(
        any(rule["tier"] == "review-guard" for rule in pr_risk.matched_rules({"filename": verdict.path, "status": "modified"}, rules))
        for verdict in verdicts
    )
    reasons = [f"주석과 테스트 이름 말고도 바뀐 파일 {changed}개"] if changed else []
    return reasons + ([f"review-guard 파일 {guarded}개"] if guarded else [])


def check_reasons(runs: list[dict]) -> list[str]:
    """이름마다 가장 최근 실행만 본다."""
    latest: dict[str, dict] = {}
    for run in sorted(runs, key=lambda run: run["id"]):
        if run["app"] == "github-actions":
            latest[run["name"]] = run
    return [f"통과하지 않은 검사: {name}" for name in CHECKS if latest.get(name, {}).get("conclusion") != "success"]


def review_reasons(head: str, comments: list[dict], author: str, to_read: Callable[[str], str] = str) -> list[str]:
    """1단의 마지막 판정, 검토 봇의 요약, 일반 코멘트."""
    last = last_round(stage1_lines(comments, author))
    passed = last is not None and last.verdict == "통과" and last.end == head
    reasons = [] if passed else ["1단의 마지막 회차가 지금 head를 통과시키지 않음"]
    summary, state, _ = read_summary(comments)
    if summary is None or not shows_verdict(state, head):
        reasons.append("검토 봇이 지금 head의 판정을 내지 않음")
    elif summary["body"].split("\n")[1] != CLEAN_HEADLINE or SUMMARY_SECTION in to_read(summary["body"]):
        reasons.append("검토 봇의 요약에 사용자가 볼 것이 있음")
    return reasons + (["사용자가 볼 코멘트가 있음"] if any(is_open_comment(comment, author) for comment in comments) else [])


def is_open_comment(comment: dict, author: str) -> bool:
    """봇의 코멘트, 작성자의 1단 결과, 항목이 없는 확인 필요 코멘트가 아닌 것."""
    login = comment["user"]["login"]
    if login == github_api.BOT_LOGIN or (login == author and is_stage1_comment(comment)):
        return False
    return (comment["body"] or "").split() != NOTHING_TO_CONFIRM.split()


def people_reasons(inlines: list[str], reviews: list[dict]) -> list[str]:
    """사용자의 리뷰는 상태가 COMMENTED여도 센다. GitHub은 자기 PR에 변경 요청을 허용하지 않는다."""
    open_reviews = [review for review in reviews if review["login"] != github_api.BOT_LOGIN and review["state"] not in SETTLED_REVIEWS]
    checks = [
        (any(login != github_api.BOT_LOGIN for login in inlines), "검토 봇이 아닌 계정의 인라인 코멘트가 있음"),
        (bool(open_reviews), "검토 봇이 아닌 계정의 리뷰가 있음"),
    ]
    return [reason for failed, reason in checks if failed]


def lines(path: str, query: str) -> list:
    return github_api.json_lines(github_api.gh(path, "--paginate", "--jq", f"{query} | @json"))


def judge(root: Path, repo: str, info: dict, main: str, rules: list[dict], docs: tuple[str, ...] = ()) -> Judgement:
    head = info["head"]["sha"]
    reasons = pull_reasons(repo, info)
    if reasons:
        return Judgement(reasons, rewords_only=False)
    reasons = text_reasons(info)
    result = merged_commit(root, main, head)
    if result is None:
        reasons.append("`main`과 충돌함")
        result = head
    if archiving := adr_archive.find(root, main, result):
        reasons += adr_archive.commit_reasons(root, archiving, docs) + adr_archive.pull_reasons(root, repo, info, archiving, docs)
        reasons += process_reasons(repo, info, lambda body: adr_archive.without_archive_items(body, archiving.numbers))
        return Judgement(reasons, rewords_only=False, kind=ARCHIVE)
    verdicts = wording_only.judge(root, main, result)
    reasons += file_reasons(verdicts, rules)
    if not verdicts or not all(verdict.same for verdict in verdicts):
        return Judgement(reasons, rewords_only=False)
    return Judgement(reasons + process_reasons(repo, info), rewords_only=True)


def process_reasons(repo: str, info: dict, to_read: Callable[[str], str] = str) -> list[str]:
    """두 종류에 함께 걸리는 조건."""
    pr, head = info["number"], info["head"]["sha"]
    events = lines(f"repos/{repo}/issues/{pr}/timeline", ".[] | .event")
    runs = lines(f"repos/{repo}/commits/{head}/check-runs", ".check_runs[] | {id, name, conclusion, app: .app.slug}")
    inlines = lines(f"repos/{repo}/pulls/{pr}/comments", ".[] | .user.login")
    reviews = lines(f"repos/{repo}/pulls/{pr}/reviews", ".[] | {login: .user.login, state}")
    # 검토 봇의 2회차부터는 직전 검토 뒤의 변경에서만 지적을 내어, 새 base와의 차이를 검토하지 않는다
    reasons = ["base를 바꾼 PR임"] if any(event in BASE_CHANGES for event in events) else []
    comments = github_api.issue_comments(repo, pr)
    return reasons + check_reasons(runs) + review_reasons(head, comments, info["user"]["login"], to_read) + people_reasons(inlines, reviews)


def main_commit(repo: str) -> str:
    return json.loads(github_api.gh(f"repos/{repo}/git/ref/heads/main"))["object"]["sha"]


def judge_open(root: Path, repo: str, number: int, rules: list[dict], docs: tuple[str, ...]) -> tuple[dict, Judgement] | None:
    """PR의 정보와 판정. PR이 닫혔으면 None이다."""
    # PR보다 `main`을 먼저 읽어야, 그 사이에 병합된 PR을 "바뀐 파일이 없음"으로 판정하지 않는다
    main_sha = main_commit(repo)
    pull = json.loads(github_api.gh(f"repos/{repo}/pulls/{number}"))
    return (pull, judge(root, repo, pull, main_sha, rules, docs)) if pull["state"] == "open" else None


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--repo", required=True)
    parser.add_argument("--pr", required=True, type=int)
    parser.add_argument("--root", type=Path, default=Path.cwd())
    parser.add_argument("--policy", type=Path, default=AGENTS_DIR / "merge-policy.json")
    parser.add_argument("--rules", type=Path, default=AGENTS_DIR / "pr-risk-rules.json")
    args = parser.parse_args(argv)
    try:
        policy = load_policy(args.policy)
        info = json.loads(github_api.gh(f"repos/{args.repo}/pulls/{args.pr}"))
        head, main_sha = info["head"]["sha"], main_commit(args.repo)
        judgement = judge(args.root, args.repo, info, main_sha, pr_risk.load_rules(args.rules)["rules"], policy.docs)
    except UNREADABLE as exc:
        print(f"판정하지 못함: {exc}", file=sys.stderr)
        return 2
    mode, reasons = policy.modes[judgement.kind], judgement.reasons
    print(f"decision={decide(mode, reasons)}\nhead={head}\nmain={main_sha}")
    for reason in reasons or (["종류가 꺼져 있음"] if mode == "off" else []):
        print(reason)
    return 0


if __name__ == "__main__":
    sys.exit(main())
