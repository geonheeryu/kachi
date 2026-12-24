"""PR 작성자의 코멘트와 1단 결과 코멘트를 가려내고, PR의 커밋을 1단 결과 코멘트와 대조한다."""

from __future__ import annotations

import json
import re
import subprocess
import sys
from collections.abc import Iterable
from typing import NamedTuple
from urllib.parse import quote

import github_api

STAGE1_MARKER = "<!-- stage1-review -->"
# 1단 결과 코멘트에서 회차마다 하나인 줄. 형식의 원본은 pr-review 스킬의 "1단 결과 코멘트" 절이다
STAGE1_ROUND = re.compile(r"- round=([0-9]+) base=([0-9a-f]{40}) end=([0-9a-f]{40}) verdict=(?:통과|수정 필요|차단)")
ROUND_NUMBER = re.compile(r"- round=([0-9]+)\b")  # 형식이 틀린 회차 줄에서도 읽는 번호
SHA = re.compile(r"[0-9a-f]{40}")
NOT_COMPARED = "대조하지 않았다."  # 1단 대조를 하지 않은 실행의 failed


class Round(NamedTuple):
    """1단의 회차 하나. base는 검토 끝 커밋(end)과 PR base의 merge-base다."""

    number: int
    base: str
    end: str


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


def stage1_lines(comments: list[dict], author: str) -> list[str]:
    """PR 작성자가 쓴 1단 결과 코멘트의 줄"""
    return [
        line.removesuffix("\r")
        for c in written_by(comments, author) if is_stage1_comment(c)
        for line in c["body"].split("\n")
    ]


def stage1_rounds(lines: list[str]) -> list[Round]:
    """1단 결과 코멘트에 적힌 회차. 판정이 통과가 아닌 회차도 든다."""
    return [Round(int(match[1]), match[2], match[3]) for line in lines if (match := STAGE1_ROUND.fullmatch(line))]


def last_round(lines: list[str]) -> Round | None:
    """번호가 가장 큰 회차. 그 번호의 줄이 하나가 아니거나 형식과 다르면 None이다. 앞 회차를 마지막으로 보지 않는다."""
    numbers = [int(match[1]) for line in lines if (match := ROUND_NUMBER.match(line))]
    newest = max(numbers, default=0)
    rounds = [item for item in stage1_rounds(lines) if item.number == newest]
    return rounds[0] if rounds and numbers.count(newest) == 1 else None


def pr_commits(repo: str, pr: int) -> dict[str, dict]:
    """PR의 커밋마다 부모(parents)와 내용의 해시(tree). API가 주는 순서를 지킨다."""
    fields = ".[] | {sha, parents: [.parents[].sha], tree: .commit.tree.sha} | @json"
    commits = github_api.json_lines(github_api.gh(f"repos/{repo}/pulls/{pr}/commits", "--paginate", "--jq", fields))
    for commit in commits:
        if not all(SHA.fullmatch(sha) for sha in (commit["sha"], commit["tree"], *commit["parents"])):
            raise ValueError(f"커밋의 SHA가 40자가 아니다: {json.dumps(commit, separators=(',', ':'))[:200]!r}")
    return {commit["sha"]: commit for commit in commits}


def with_ancestors(commits: dict[str, dict], starts: Iterable[str]) -> set[str]:
    """starts와 그 조상 가운데 commits에 든 것."""
    found, waiting = set(), list(starts)
    while waiting:
        sha = waiting.pop()
        if sha in commits and sha not in found:
            found.add(sha)
            waiting += commits[sha]["parents"]
    return found


def tree_of(repo: str, sha: str) -> str:
    tree = github_api.gh(f"repos/{repo}/git/commits/{sha}", "--jq", ".tree.sha").strip()
    if not SHA.fullmatch(tree):
        raise ValueError(f"tree의 SHA가 40자가 아니다: {tree[:200]!r}")
    return tree


def unchanged_merges(repo: str, commits: dict[str, dict], covered: set[str]) -> set[str]:
    """1단 리뷰를 면제하는 병합 커밋. 앞 PR이 squash로 병합된 main을, 앞 PR의 커밋이 이미 든 브랜치에 병합한 것이다.

    결과의 내용이 첫 부모와 같고, 둘째 부모인 main 커밋의 내용이 첫 부모까지의 커밋 가운데 covered에 든 것의 내용과 같아야 한다.
    base가 main인 PR의 커밋 목록 전체를 받아야 한다. 그래야 목록에 없는 둘째 부모가 main에 있는 커밋이다.
    push gate(githooks/review_gate.py의 is_unchanged_merge)도 이 커밋을 면제한다.
    """
    found = set()
    for sha, commit in commits.items():
        if sha in covered or len(commit["parents"]) != 2:
            continue
        first, second = commit["parents"]
        if first not in commits or second in commits or commit["tree"] != commits[first]["tree"]:
            continue
        reviewed = {commits[own]["tree"] for own in with_ancestors(commits, [first]) & covered}
        if reviewed and tree_of(repo, second) in reviewed:
            found.add(sha)
    return found


def patch_id(diff: str) -> str:
    """diff 전체의 지문. 바뀐 것이 없거나, github_api.gh가 UTF-8이 아닌 바이트를 U+FFFD로 바꿔 원문을 알 수 없으면 빈 문자열이다."""
    if "\ufffd" in diff:
        return ""
    done = subprocess.run(["git", "patch-id", "--verbatim"], input=diff.encode("utf-8"), capture_output=True)
    if done.returncode != 0:
        raise RuntimeError(f"git patch-id 실패: {done.stderr.decode('utf-8', 'replace').strip()}")
    return done.stdout.decode("ascii").strip()


def carries_last_round(repo: str, last: Round, base: str, head: str) -> bool:
    """PR 전체의 diff가 1단의 마지막 회차까지 본 diff와 같은지 본다. 같으면 PR의 커밋이 모두 1단의 기록을 이어받는다.

    앞 회차와는 견주지 않는다. 앞 회차와 같은 diff는 뒤 회차의 수정이 rebase에서 빠진 것이다.
    PR의 diff는 PR 번호가 아니라 검토 커밋(head)으로 받는다. 실행 중에 새 커밋이 올라와도 대조한 커밋 목록의 diff다.
    push gate(githooks/review_gate.py의 carried_commits)는 로컬의 diff로 견준다.
    """
    ranges = (f"{last.base}...{last.end}", f"{quote(base)}...{head}")
    reviewed, current = (
        patch_id(github_api.gh(f"repos/{repo}/compare/{commits}", "-H", "Accept: application/vnd.github.diff")) for commits in ranges
    )
    return bool(reviewed) and reviewed == current


def compare_stage1(repo: str, pr: int, info: dict, comments: list[dict], head: str) -> dict:
    """PR의 커밋 가운데 1단 결과 코멘트의 어느 검토 끝 커밋과도 같지 않고 그 조상도 아닌 것을 찾는다. 면제하는 병합 커밋은 뺀다.

    남은 커밋이 있으면 PR 전체가 마지막 회차의 기록을 이어받는지 본다. 남은 커밋이 없을 때도 보면 조회 실패 하나로 대조가 실패한다.
    커밋을 다 받지 못했거나 면제나 이어받기를 판정하지 못했으면 예외를 내지 않고 failed에 까닭을 적는다.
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
    lines = stage1_lines(comments, (info.get("user") or {}).get("login") or "")
    covered = with_ancestors(commits, (item.end for item in stage1_rounds(lines)))
    base = (info.get("base") or {}).get("ref") or ""
    if base == "main":
        try:
            covered |= unchanged_merges(repo, commits, covered)
        except (RuntimeError, OSError, ValueError) as error:
            print(f"병합 커밋의 내용을 읽지 못했다: {error!r}", file=sys.stderr)
            return stage1_result(failed="병합 커밋의 내용을 확인하지 못했다.")
    unreviewed = [sha[:7] for sha in commits if sha not in covered]
    if unreviewed and (last := last_round(lines)):
        try:
            unreviewed = [] if carries_last_round(repo, last, base, head) else unreviewed
        except (RuntimeError, OSError, ValueError) as error:
            print(f"1단이 본 범위의 diff를 읽지 못했다: {error!r}", file=sys.stderr)
            return stage1_result(failed="1단이 본 범위의 diff를 확인하지 못했다.")
    return stage1_result(len(commits), unreviewed)


def latest_author_comment(comments: list[dict], author: str) -> int:
    """PR 작성자가 쓴 일반 코멘트의 최대 ID. 없으면 0이다."""
    return max((int(c.get("id") or 0) for c in author_comments(comments, author)), default=0)
