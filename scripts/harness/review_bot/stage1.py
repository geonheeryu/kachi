"""PR 작성자의 코멘트와 1단 결과 코멘트를 가려내고, PR의 커밋을 1단 결과 코멘트와 대조한다."""

from __future__ import annotations

import json
import re
import sys

import github_api

STAGE1_MARKER = "<!-- stage1-review -->"
# 1단 결과 코멘트에서 회차마다 하나인 줄. 형식의 원본은 pr-review 스킬의 "1단 결과 코멘트" 절이다
STAGE1_ROUND = re.compile(r"- round=[0-9]+ end=([0-9a-f]{40}) verdict=(?:통과|수정 필요|차단)")
NOT_COMPARED = "대조하지 않았다."  # 1단 대조를 하지 않은 실행의 failed


def stage1_result(commits: int = 0, unreviewed: list[str] | None = None, failed: str = "") -> dict:
    """1단 대조의 결과. commits는 대조한 커밋 수, unreviewed는 1단 미확인 커밋(7자), failed는 대조하지 못한 까닭이다."""
    return {"commits": commits, "unreviewed": unreviewed or [], "failed": failed}


def is_stage1_comment(comment: dict) -> bool:
    return (comment.get("body") or "").split("\n", 1)[0].strip() == STAGE1_MARKER


def written_by(comments: list[dict], author: str) -> list[dict]:
    return [c for c in comments if (c.get("user") or {}).get("login") == author]


def author_comments(comments: list[dict], author: str) -> list[dict]:
    """PR 작성자가 쓴 일반 코멘트. 첫 줄이 STAGE1_MARKER인 1단 결과 코멘트는 작성 세션의 기록이라 뺀다."""
    return [c for c in written_by(comments, author) if not is_stage1_comment(c)]


def stage1_ends(comments: list[dict], author: str) -> set[str]:
    """PR 작성자가 쓴 1단 결과 코멘트에 적힌 검토 끝 커밋. 판정이 통과가 아닌 회차의 것도 든다."""
    lines = [
        line.removesuffix("\r")
        for c in written_by(comments, author) if is_stage1_comment(c)
        for line in c["body"].split("\n")
    ]
    return {match[1] for line in lines if (match := STAGE1_ROUND.fullmatch(line))}


def pr_commits(repo: str, pr: int) -> dict[str, list[str]]:
    """PR의 커밋과 그 부모. API가 주는 순서를 지킨다."""
    commits = github_api.json_lines(github_api.gh(f"repos/{repo}/pulls/{pr}/commits", "--paginate", "--jq", ".[] | {sha, parents: [.parents[].sha]} | @json"))
    for commit in commits:
        if not all(re.fullmatch(r"[0-9a-f]{40}", sha) for sha in (commit["sha"], *commit["parents"])):
            raise ValueError(f"커밋의 SHA가 40자가 아니다: {json.dumps(commit, separators=(',', ':'))[:200]!r}")
    return {commit["sha"]: commit["parents"] for commit in commits}


def compare_stage1(repo: str, pr: int, info: dict, comments: list[dict], head: str) -> dict:
    """PR의 커밋 가운데 1단 결과 코멘트의 어느 검토 끝 커밋과도 같지 않고 그 조상도 아닌 것을 찾는다.

    커밋을 다 받지 못했으면 예외를 내지 않고 failed에 까닭을 적는다.
    """
    try:
        commits = pr_commits(repo, pr)
    except (RuntimeError, OSError, ValueError, KeyError, TypeError) as error:
        print(f"PR의 커밋 목록을 읽지 못했다: {error!r}", file=sys.stderr)
        return stage1_result(failed="커밋 목록을 받지 못했다.")
    # 이 API는 커밋을 250개까지만 준다
    if len(commits) != info.get("commits"):
        return stage1_result(failed="받은 커밋 수가 PR의 커밋 수와 다르다.")
    if head not in commits:
        return stage1_result(failed="받은 커밋 목록에 검토 커밋이 없다.")
    covered, waiting = set(), list(stage1_ends(comments, (info.get("user") or {}).get("login") or ""))
    while waiting:
        sha = waiting.pop()
        if sha in commits and sha not in covered:
            covered.add(sha)
            waiting += commits[sha]
    return stage1_result(len(commits), [sha[:7] for sha in commits if sha not in covered])


def latest_author_comment(comments: list[dict], author: str) -> int:
    """PR 작성자가 쓴 일반 코멘트의 최대 ID. 없으면 0이다."""
    return max((int(c.get("id") or 0) for c in author_comments(comments, author)), default=0)
