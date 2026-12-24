#!/usr/bin/env python3
"""부모 이슈를 가리키는 열린 PR의 spec-check 실행을 다시 돌린다.

PR마다 head 커밋의 가장 최근 실행 하나를 다시 돌린다. 다시 돌린 실행은 처음 이벤트의 PR 번호로 지금 스펙을 읽는다.
돌고 있는 실행은 바뀌기 전의 스펙을 읽었을 수 있어 끝난 뒤에 다시 돌린다.
실행이 없는 PR은 지나친다. spec-check 워크플로가 생기기 전에 올린 커밋이거나 base와 충돌하는 PR이다.
GitHub은 실행 하나를 50번까지, 처음 실행한 뒤 30일까지만 다시 돌려 준다.

Usage:
  python3 scripts/harness/spec_recheck.py --repo O/R --issue N
exit 0 다시 돌릴 것을 모두 돌림, 1 다시 돌리지 못한 PR이 있음, 2 PR 목록을 읽지 못함
"""
from __future__ import annotations

import argparse
import sys
import time

import github_api
from review_bot.text import log_line, plain
from spec_check import MESSAGE_MAX, Unreadable, issue_lines, read, read_json

WORKFLOW = "spec-check.yml"
WAIT_SECONDS = 600
POLL_SECONDS = 10


def open_pulls(repo: str, issue: int) -> list[dict]:
    """이슈 줄이 그 부모를 가리키는 열린 PR. fork의 PR은 spec-check가 돌지 않으므로 뺀다."""
    fields = ".[] | {number, body, sha: .head.sha, repo: .head.repo.full_name} | @json"
    try:
        pulls = github_api.json_lines(read(f"repos/{repo}/pulls?state=open&per_page=100", "--paginate", "--jq", fields))
    except ValueError as exc:
        raise Unreadable(f"열린 PR 목록의 응답을 읽지 못했다: {exc}") from exc
    return [
        pull for pull in pulls
        if pull["repo"] == repo and any(line["issue"] == issue for line in issue_lines(pull["body"] or ""))
    ]


def latest_run(repo: str, sha: str) -> dict | None:
    found = read_json(f"repos/{repo}/actions/workflows/{WORKFLOW}/runs?event=pull_request&head_sha={sha}&per_page=100")
    return max(found["workflow_runs"], key=lambda run: run["id"], default=None)


def rerun(repo: str, run_id: int) -> None:
    try:
        github_api.gh(f"repos/{repo}/actions/runs/{run_id}/rerun", "-X", "POST")
    except (OSError, RuntimeError) as exc:
        raise Unreadable(str(exc)) from exc


def recheck(repo: str, pull: dict) -> str | None:
    """실행을 다시 돌렸거나 실행이 없으면 그 결과를, 아직 돌고 있으면 None을 돌려준다."""
    run = latest_run(repo, pull["sha"])
    if run is None:
        return "spec-check 실행이 없어 지나친다"
    if run["status"] != "completed":
        return None
    rerun(repo, run["id"])
    return f"실행 {run['id']}을 다시 돌린다"


def recheck_all(repo: str, pulls: list[dict]) -> bool:
    """모든 PR을 처리했는지 돌려준다. 기다리는 시간은 PR 전체를 합쳐 WAIT_SECONDS까지다."""
    deadline = time.monotonic() + WAIT_SECONDS
    done = True
    while pulls:
        running = []
        for pull in pulls:
            try:
                result = recheck(repo, pull)
            except Unreadable as exc:
                done = False
                result = f"다시 돌리지 못했다. PR 본문을 고치거나 push하면 새 실행이 생긴다: {exc}"
            if result is None:
                running.append(pull)
            else:
                print(log_line(plain(f"PR #{pull['number']}: {result}", MESSAGE_MAX)))
        pulls = running
        if pulls and time.monotonic() >= deadline:
            for pull in pulls:
                print(f"PR #{pull['number']}: 돌고 있는 실행이 {WAIT_SECONDS}초 안에 끝나지 않았다")
            return False
        if pulls:
            time.sleep(POLL_SECONDS)
    return done


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--repo", required=True)
    parser.add_argument("--issue", type=int, required=True)
    args = parser.parse_args(argv)
    try:
        pulls = open_pulls(args.repo, args.issue)
    except Unreadable as exc:
        print(f"열린 PR을 읽지 못했다: {exc}", file=sys.stderr)
        return 2
    if not pulls:
        print(f"#{args.issue}을 가리키는 열린 PR이 없다")
    return 0 if recheck_all(args.repo, pulls) else 1


if __name__ == "__main__":
    sys.exit(main())
