#!/usr/bin/env python3
"""자동 병합의 종류에 드는 열린 PR에 판정 코멘트를 쓴다. 병합하지 않는다.

종류는 주석과 테스트 이름만 바꾼 PR과 ADR을 지운 PR이다. 조건은 docs/자동병합.md에 있고 판정은 merge_policy.py가 한다.
그 밖의 PR, draft, base가 `main`이 아닌 PR, 다른 계정이나 fork의 PR에는 코멘트를 새로 달지 않는다. 앞서 단 코멘트가 있으면 사용자가 병합하는 것으로 고친다.
코멘트는 PR마다 하나이고, 판정이나 head 커밋이 바뀔 때만 고친다.

병합할 PR의 번호를 step의 output `mergeable`로 낸다(공백으로 구분, 없으면 빈 값). 병합은 merge_pulls.py가 한다.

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
DESCRIPTIONS = {
    merge_policy.KIND: "주석과 테스트 이름만 바꾼 PR이고",
    merge_policy.ARCHIVE: "끝난 ADR을 보관 저장소로 옮긴 PR이고",
}
MERGED_HEADLINE = "### 자동 병합: 병합함"


def open_pulls(repo: str) -> list[int]:
    return merge_policy.lines(f"repos/{repo}/pulls?state=open&per_page=100", ".[] | .number")


def render(mode: str, head: str, reasons: list[str], kind: str = merge_policy.KIND) -> str:
    decision, description = merge_policy.decide(mode, reasons), DESCRIPTIONS[kind]
    lines = [MARKER, HEADLINES[decision], f"판정 커밋 {head[:7]} · 조건은 `docs/자동병합.md`에 있다.", ""]
    if decision == "observe":
        cause = "저장소 변수 `LOOP_MERGE_HALT`로 자동 병합을 중지해 두어" if mode == merge_policy.HALTED else "정책의 `mode`가 `observe`라"
        lines.append(f"{description} 조건을 모두 채웠다. {cause} 사용자가 병합한다.")
    elif decision == "merge":
        lines.append(f"{description} 조건을 모두 채웠다.")
    elif reasons:
        lines += ["채우지 못한 조건:"] + [f"- {reason}" for reason in reasons]
    else:
        lines.append(f"{description} 조건을 모두 채웠지만, 자동 병합의 종류가 꺼져 있다.")
    return "\n".join(lines) + "\n"


def slack_result(sent: bool) -> str:
    return "Slack 알림을 보냄" if sent else "Slack 알림을 보내지 못함"


def render_merged(commit: str, result: str, sent: bool) -> str:
    return "\n".join([MARKER, MERGED_HEADLINE, f"커밋 {commit[:7]} · {result} · {slack_result(sent)}"]) + "\n"


def has_headline(comment: dict | None, headline: str) -> bool:
    return comment is not None and comment["body"].splitlines()[1:2] == [headline]


def is_mergeable(comment: dict | None) -> bool:
    """자동 병합의 대상으로 판정한 코멘트인지."""
    return has_headline(comment, HEADLINES["merge"])


def is_notified(comment: dict | None) -> bool:
    """병합하고 Slack 알림까지 보낸 코멘트인지."""
    return has_headline(comment, MERGED_HEADLINE) and comment["body"].rstrip().endswith(slack_result(True))


def own_comment(comments: list[dict]) -> dict | None:
    """워크플로 계정이 쓴 판정 코멘트. 다른 계정이 표지를 흉내 낸 코멘트는 무시한다."""
    mine = [comment for comment in comments if comment["user"]["login"] == github_api.BOT_LOGIN and (comment["body"] or "").startswith(MARKER)]
    return mine[-1] if mine else None


def report(repo: str, pull: dict, mode: str, judgement: merge_policy.Judgement) -> None:
    own = own_comment(github_api.issue_comments(repo, pull["number"]))
    body = render(mode, pull["head"]["sha"], judgement.reasons, judgement.kind)
    in_kind = judgement.rewords_only or judgement.kind == merge_policy.ARCHIVE
    if own is None and not in_kind or own is not None and own["body"].strip() == body.strip():
        return
    put_comment(repo, pull["number"], own, body)


def write_comment(repo: str, number: int, body: str) -> None:
    put_comment(repo, number, own_comment(github_api.issue_comments(repo, number)), body)


def put_comment(repo: str, number: int, own: dict | None, body: str) -> None:
    path, method = (f"repos/{repo}/issues/comments/{own['id']}", "PATCH") if own else (f"repos/{repo}/issues/{number}/comments", "POST")
    github_api.gh(path, "-X", method, "--input", "-", stdin=json.dumps({"body": body}))


def judge_and_report(root: Path, repo: str, number: int, policy: merge_policy.Policy, rules: list[dict]) -> tuple[str, str]:
    """판정과 로그에 적을 글."""
    judged = merge_policy.judge_open(root, repo, number, rules, policy.docs)
    if judged is None:
        return "user", "이미 닫힘"
    pull, judgement = judged
    mode = policy.modes[judgement.kind]
    report(repo, pull, mode, judgement)
    decision = merge_policy.decide(mode, judgement.reasons)
    return decision, " / ".join([decision, *judgement.reasons])


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--repo", required=True)
    parser.add_argument("--root", type=Path, default=Path.cwd())
    parser.add_argument("--policy", type=Path, default=merge_policy.AGENTS_DIR / "merge-policy.json")
    parser.add_argument("--rules", type=Path, default=merge_policy.AGENTS_DIR / "pr-risk-rules.json")
    args = parser.parse_args(argv)
    try:
        policy, rules = merge_policy.load_policy(args.policy), pr_risk.load_rules(args.rules)["rules"]
        numbers = open_pulls(args.repo)
    except merge_policy.UNREADABLE as exc:
        print(f"정책이나 PR 목록을 읽지 못함: {exc}", file=sys.stderr)
        return 2
    failed, mergeable = False, []
    for number in numbers:
        try:
            decision, result = judge_and_report(args.root, args.repo, number, policy, rules)
            mergeable += [str(number)] if decision == "merge" else []
        except merge_policy.UNREADABLE as exc:
            failed, result = True, f"판정하거나 코멘트를 쓰지 못함: {exc}"
        print(log_line(plain(f"PR #{number}: {result}", MESSAGE_MAX)))
    github_api.set_output("mergeable", " ".join(mergeable))
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
