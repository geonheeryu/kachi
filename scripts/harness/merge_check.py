#!/usr/bin/env python3
"""자동 병합에서 빠진 일을 찾아 Slack으로 알린다. 병합하지 않는다.

- 자동으로 병합됐지만 Slack 알림을 보냈다는 기록이 없는 PR: 병합한 커밋을 비교하고 알림과 코멘트를 다시 쓴다.
- 조건을 채웠다는 코멘트가 달린 뒤 병합되지 않은 PR
- merge-policy 워크플로가 성공하지 않은 시간

기준 시간과 처리는 docs/자동병합.md에 있다. 자동 병합의 조건은 다시 판정하지 않는다.

Usage: python3 scripts/harness/merge_check.py --repo O/R [--root PATH] [--policy PATH]
환경 변수: GH_TOKEN 읽기와 코멘트, SLACK_WEBHOOK_URL 알림을 받을 주소
exit 0 빠진 일이 없거나 모두 알림, 1 확인·비교·알림·코멘트 가운데 실패한 것이 있거나 병합한 커밋에 종류에 들지 않는 변경이 있음, 2 정책이나 환경 변수를 읽지 못함
"""
from __future__ import annotations

import argparse
import json
import os
import sys
from datetime import datetime, timedelta, timezone
from pathlib import Path

import github_api
import merge_policy
import merge_pulls
import merge_report
from review_bot.text import log_line, plain

WORKFLOW = "merge-policy.yml"
MERGES_WITHIN = timedelta(days=7)
# 도는 merge job이 알림과 코멘트를 마칠 시간
MERGE_SETTLES_AFTER = timedelta(hours=1)
UNMERGED_AFTER = timedelta(hours=1)
UNSUCCESSFUL_AFTER = timedelta(hours=6)
# PR 목록 API에는 병합한 계정이 없다
MERGED_PULLS = """query($search: String!, $endCursor: String) {
  search(query: $search, type: ISSUE, first: 100, after: $endCursor) {
    pageInfo { hasNextPage endCursor }
    nodes { ... on PullRequest { number mergedBy { __typename } } }
  }
}"""


def timestamp(at: datetime) -> str:
    return at.strftime("%Y-%m-%dT%H:%M:%SZ")


def elapsed(now: datetime, at: str) -> timedelta:
    return now - datetime.fromisoformat(at)


def app_merged_pulls(repo: str, now: datetime) -> list[int]:
    period = f"{timestamp(now - MERGES_WITHIN)}..{timestamp(now - MERGE_SETTLES_AFTER)}"
    return github_api.json_lines(github_api.gh(
        "graphql", "--paginate", "-f", f"query={MERGED_PULLS}", "-f", f"search=repo:{repo} is:pr is:merged merged:{period}",
        "--jq", '.data.search.nodes[] | select(.mergedBy.__typename == "Bot") | .number',
    ))


def own_comment(repo: str, number: int) -> dict | None:
    return merge_report.own_comment(github_api.issue_comments(repo, number))


def finish_merge(root: Path, repo: str, number: int, slack_url: str, docs: tuple[str, ...]) -> tuple[bool, str] | None:
    """알림을 보낸 기록이 없는 병합의 비교, 알림, 코멘트. 기록이 있으면 None이다."""
    if merge_report.is_notified(own_comment(repo, number)):
        return None
    pull = json.loads(github_api.gh(f"repos/{repo}/pulls/{number}"))
    return merge_pulls.compare_and_notify(root, repo, pull, pull["merge_commit_sha"], slack_url, docs)


def unmerged(repo: str, number: int, now: datetime) -> str | None:
    comment = own_comment(repo, number)
    if not merge_report.is_mergeable(comment) or (waited := elapsed(now, comment["updated_at"])) < UNMERGED_AFTER:
        return None
    hours = int(waited / timedelta(hours=1))
    return f"PR #{number}이 자동 병합의 조건을 채웠지만 {hours}시간 동안 병합되지 않음: https://github.com/{repo}/pull/{number}"


def unsuccessful_workflow(repo: str, now: datetime) -> str | None:
    runs = json.loads(github_api.gh(f"repos/{repo}/actions/workflows/{WORKFLOW}/runs?status=success&per_page=1"))["workflow_runs"]
    if runs and elapsed(now, runs[0]["created_at"]) < UNSUCCESSFUL_AFTER:
        return None
    hours = int(UNSUCCESSFUL_AFTER / timedelta(hours=1))
    return f"자동 병합 워크플로가 {hours}시간 넘게 성공하지 않음: https://github.com/{repo}/actions/workflows/{WORKFLOW}"


def check(root: Path, repo: str, now: datetime, slack_url: str, docs: tuple[str, ...] = ()) -> bool:
    """모두 확인하고 알렸는지. 하나를 읽지 못해도 나머지를 확인한다."""
    succeeded, findings = True, []

    def attempt(name: str, action):
        nonlocal succeeded
        try:
            return action()
        except merge_policy.UNREADABLE as exc:
            succeeded = False
            print(log_line(plain(f"{name}: 확인하지 못함: {exc}", merge_report.MESSAGE_MAX)))
            return None

    for number in attempt("자동으로 병합한 PR", lambda: app_merged_pulls(repo, now)) or []:
        if finished := attempt(f"PR #{number}", lambda: finish_merge(root, repo, number, slack_url, docs)):
            succeeded = succeeded and finished[0]
            print(log_line(f"PR #{number}: {finished[1]}"))
    for number in attempt("열린 PR", lambda: merge_report.open_pulls(repo)) or []:
        findings.append(attempt(f"PR #{number}", lambda: unmerged(repo, number, now)))
    findings.append(attempt(WORKFLOW, lambda: unsuccessful_workflow(repo, now)))

    if found := [finding for finding in findings if finding]:
        print("\n".join(found))
        succeeded = merge_pulls.notify(slack_url, "\n".join(found)) and succeeded
    return succeeded


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--repo", required=True)
    parser.add_argument("--root", type=Path, default=Path.cwd())
    parser.add_argument("--policy", type=Path, default=merge_policy.AGENTS_DIR / "merge-policy.json")
    args = parser.parse_args(argv)
    slack_url = os.environ.get("SLACK_WEBHOOK_URL")
    if not slack_url:
        print("SLACK_WEBHOOK_URL이 있어야 한다", file=sys.stderr)
        return 2
    try:
        docs = merge_policy.load_policy(args.policy).docs
    except merge_policy.UNREADABLE as exc:
        print(f"정책을 읽지 못함: {exc}", file=sys.stderr)
        return 2
    return 0 if check(args.root, args.repo, datetime.now(timezone.utc), slack_url, docs) else 1


if __name__ == "__main__":
    sys.exit(main())
