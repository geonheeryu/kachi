#!/usr/bin/env python3
# harness-hook
"""push할 커밋마다 1단 리뷰와 실행 검증의 git note가 있는지 확인한다.

pre-push 훅이 옆에 설치된 사본을 부르고 stdin의 ref 줄을 넘긴다. 설치된 뒤 혼자 돌므로 표준 라이브러리만 쓴다.
note(refs/notes/kachi-review)의 형식은 pr-review 스킬의 "git notes" 절에 있다. 판정 값으로는 막지 않는다.
내용이 바뀌지 않는 병합 커밋과, 변경 내용이 통과한 회차와 같은 범위의 커밋에는 1단 리뷰의 note를 요구하지 않는다.

모드는 이 clone의 `git config --local kachi.reviewGate`다. 없거나 모르는 값이면 enforce다.
  enforce  note가 없거나 모자란 커밋이 있으면 push를 막는다
  observe  gate.log에 남기고 통과시킨다
  off      검사하지 않는다

Usage:
  review_gate.py                        pre-push의 stdin을 읽어 판정한다
  review_gate.py requirements <범위>    범위의 커밋이 요구하는 실행 검증을 한 줄에 하나씩 쓴다
"""

from __future__ import annotations

import re
import subprocess
import sys
from collections.abc import Iterable
from datetime import datetime, timezone
from pathlib import Path

NOTES_REF = "kachi-review"
MODES = ("enforce", "observe", "off")
SERVICE, HARNESS, NONE = "service", "harness", "none"
HARNESS_DIRS = (".agents/", ".claude/", ".github/", "scripts/", "prompts/")
HARNESS_FILES = ("harness.json",)
# note에서 1단 리뷰의 회차를 적은 줄. 형식의 원본은 pr-review 스킬의 "git notes" 절이다
STAGE1 = re.compile(r"stage1: (?P<verdict>통과|수정 필요|차단) round=[0-9]+ base=(?P<base>[0-9a-f]{40}) end=(?P<end>[0-9a-f]{40})")


class GateError(Exception):
    """git이 실패해 판정하지 못한 경우"""


def git(*args: str, check: bool = True, stdin: str | None = None) -> str:
    done = subprocess.run(["git", *args], input=stdin, capture_output=True, text=True, errors="surrogateescape")
    if check and done.returncode != 0:
        raise GateError(f"git {args[0]} 실패: {done.stderr.strip()}")
    return done.stdout if done.returncode == 0 else ""


def mode() -> str:
    """--local로 읽는다. `git -c`와 환경 변수로 준 값은 모드를 바꾸지 못한다."""
    value = git("config", "--local", "--get", "kachi.reviewGate", check=False).strip()
    return value if value in MODES else "enforce"


def classify(path: str) -> str:
    if path.startswith(HARNESS_DIRS) or path in HARNESS_FILES:
        return HARNESS
    return NONE if path.endswith(".md") else SERVICE


def changed_paths(sha: str) -> list[str]:
    """커밋이 바꾼 경로. 병합 커밋은 첫 부모와, 루트 커밋은 빈 트리와 비교한다. 이름을 바꾼 파일은 두 경로가 모두 든다."""
    parents = git("rev-list", "--parents", "-n", "1", sha).split()[1:]
    base = parents[0] if parents else git("hash-object", "-t", "tree", "--stdin", stdin="").strip()
    return [path for path in git("diff", "--name-only", "--no-renames", "-z", base, sha).split("\0") if path]


def requirements(shas: list[str]) -> list[str]:
    """커밋들이 요구하는 실행 검증의 합. none은 다른 값이 없을 때만 남는다."""
    found = {classify(path) for sha in shas for path in changed_paths(sha)}
    return [name for name in (SERVICE, HARNESS) if name in found] or [NONE]


def commits_in(commit_range: str) -> list[str]:
    """범위의 커밋 가운데 origin/main에 없는 것. gate가 커밋마다 검사하므로 병합으로 들어온 로컬 브랜치의 커밋도 센다."""
    return git("rev-list", commit_range, "--not", "origin/main").split()


def pushed_commits(lines: list[str]) -> list[str]:
    """push가 원격에 새로 올리는 커밋. 브랜치 삭제와 태그는 보지 않는다."""
    commits: dict[str, None] = {}
    for line in lines:
        fields = line.split()
        if len(fields) != 4:
            continue
        local_sha, remote_ref = fields[1], fields[2]
        if not local_sha.strip("0") or remote_ref.startswith("refs/tags/"):
            continue
        commits.update(dict.fromkeys(git("rev-list", local_sha, "--not", "--remotes=origin").split()))
    return list(commits)


def lines_of(text: str) -> list[str]:
    return [" ".join(line.split()) for line in text.splitlines()]


def note_lines(sha: str) -> list[str]:
    return lines_of(git("notes", f"--ref={NOTES_REF}", "show", sha, check=False))


def has_stage1(note: list[str]) -> bool:
    return any(STAGE1.fullmatch(line) for line in note)


def tree_of(sha: str) -> str:
    return git("rev-parse", f"{sha}^{{tree}}").strip()


def on_main(sha: str) -> bool:
    """origin/main이 없으면 git이 실패하고 False다."""
    done = subprocess.run(["git", "merge-base", "--is-ancestor", sha, "origin/main"], capture_output=True)
    return done.returncode == 0


def is_unchanged_merge(sha: str) -> bool:
    """1단 리뷰를 면제하는 병합 커밋인지 본다. 앞 PR이 squash로 병합된 main을, 앞 PR의 커밋이 이미 든 브랜치에 병합한 것이다.

    결과의 내용이 첫 부모와 같고, 둘째 부모인 main 커밋의 내용이 첫 부모의 이력에서 1단이 본 커밋의 내용과 같아야 한다.
    2단의 대조(review_bot/stage1.py의 unchanged_merges)는 base가 main인 PR에서만 이 커밋을 면제한다.
    """
    parents = git("rev-list", "--parents", "-n", "1", sha).split()[1:]
    if len(parents) != 2 or tree_of(sha) != tree_of(parents[0]) or not on_main(parents[1]):
        return False
    merged = tree_of(parents[1])
    own = git("rev-list", "--no-commit-header", "--format=%H %T", parents[0], "--not", "origin/main").splitlines()
    return any(tree == merged and has_stage1(note_lines(commit)) for commit, tree in (line.split() for line in own))


def trees_of(shas: Iterable[str]) -> dict[str, str]:
    """커밋마다 내용의 해시(tree). 이 저장소에 없는 커밋은 뺀다."""
    shas = list(shas)
    asked = "".join(f"{sha}^{{tree}}\n" for sha in shas)
    found = git("cat-file", "--batch-check=%(objectname)", stdin=asked).splitlines()
    return {sha: tree for sha, tree in zip(shas, found) if not tree.endswith(" missing")}


def patch_ids(pairs: Iterable[tuple[str, str]]) -> list[tuple[str, str]]:
    """tree 쌍(시작, 끝)마다 diff의 지문. (시작 tree, 지문)으로 돌려주고, 두 tree가 같으면 지문이 없어 뺀다.

    diff는 바이트로 넘긴다. 글자로 읽으면 CRLF가 LF로 바뀌어 다른 변경의 지문이 같아진다.
    """
    asked = "".join(f"{start} {end}\n" for start, end in pairs).encode()
    diff = subprocess.run(["git", "diff-tree", "--stdin", "-p", "--full-index"], input=asked, capture_output=True)
    ids = subprocess.run(["git", "patch-id", "--verbatim"], input=diff.stdout, capture_output=True)
    if diff.returncode != 0 or ids.returncode != 0:
        raise GateError(f"diff의 지문을 만들지 못함: {(diff.stderr + ids.stderr).decode(errors='replace').strip()}")
    # patch-id는 diff 앞에 적힌 첫 해시를 지문 뒤에 붙인다. 여기서는 시작 tree다
    return [(start, patch_id) for patch_id, start in (line.split() for line in ids.stdout.decode().splitlines())]


def passed_patch_ids() -> set[str]:
    """이어받을 수 있는 회차마다, PR의 base부터 검토 끝 커밋까지의 지문.

    판정이 통과이고 뒤 회차에 덮이지 않은 회차만 든다. 다른 회차가 본 범위의 중간까지와 지문이 같으면 덮인 회차다.
    덮인 회차를 이어받으면 뒤 회차의 수정 커밋이 rebase에서 빠져도 통과한다. 커밋이 이 저장소에 남아 있지 않은 회차는 뺀다.
    """
    notes = git("notes", f"--ref={NOTES_REF}", "list", check=False).splitlines()
    text = git("cat-file", "--batch", stdin="".join(f"{line.split()[0]}\n" for line in notes))
    rounds = {match.group("verdict", "base", "end") for line in lines_of(text) if (match := STAGE1.fullmatch(line))}
    present = trees_of({sha for _, base, end in rounds for sha in (base, end)})
    passed: set[str] = set()
    replaced: set[str] = set()
    for verdict, base, end in rounds:
        if base not in present or end not in present:
            continue
        whole = {patch_id for _, patch_id in patch_ids([(present[base], present[end])])}
        if verdict == "통과":
            passed |= whole
        starts = {sha: git("merge-base", base, sha).strip() for sha in git("rev-list", f"{base}..{end}").split() if sha != end}
        trees = trees_of({*starts, *starts.values()})
        replaced |= {patch_id for _, patch_id in patch_ids((trees[start], trees[sha]) for sha, start in starts.items())} - whole
    return passed - replaced


def carried_commits(shas: list[str]) -> set[str]:
    """1단 리뷰의 기록을 이어받는 커밋. rebase로 sha만 바뀐 범위의 커밋이다.

    shas의 커밋에서 끝나는 범위 가운데, diff 전체의 지문이 통과한 회차의 것과 같은 범위에 든 커밋을 찾는다.
    커밋 하나씩 견주지 않는다. 뒤 회차의 수정 커밋이 rebase에서 빠져도 남은 커밋의 지문은 그대로다.
    범위의 시작은 끝 커밋의 조상에서 찾는다. 앞 단계 위에 쌓인 브랜치의 base를 모르기 때문이다.
    """
    if not shas or not (passed := passed_patch_ids()):
        return set()
    carried: set[str] = set()
    for end in shas:
        fork = git("merge-base", end, "origin/main", check=False).strip()
        if end in carried or not fork:
            continue
        trees = trees_of([*commits_in(end), fork])
        matched = {tree for tree, patch_id in patch_ids((tree, trees[end]) for tree in set(trees.values())) if patch_id in passed}
        for start in (sha for sha, tree in trees.items() if tree in matched):
            carried.update(commits_in(f"{start}..{end}"))
    return carried


def missing_lines(sha: str, needs_stage1: bool) -> list[str]:
    """커밋의 note에 빠진 줄"""
    note = note_lines(sha)
    missing = ["stage1:"] if needs_stage1 else []
    wanted = [f"verify: {name} pass" for name in requirements([sha]) if name != NONE]
    return missing + [line for line in wanted if line not in note]


def commits_with_gaps(shas: list[str]) -> list[tuple[str, list[str]]]:
    """note가 모자란 커밋과 빠진 줄"""
    unreviewed = [sha for sha in shas if not has_stage1(note_lines(sha)) and not is_unchanged_merge(sha)]
    needs_stage1 = set(unreviewed) - carried_commits(unreviewed)
    return [(sha, missing) for sha in shas if (missing := missing_lines(sha, sha in needs_stage1))]


def write_log(gate_mode: str, count: int) -> None:
    directory = Path(git("rev-parse", "--git-path", "kachi-review").strip())
    directory.mkdir(parents=True, exist_ok=True)
    now = datetime.now(timezone.utc).isoformat(timespec="seconds")
    with open(directory / "gate.log", "a", encoding="utf-8") as handle:
        handle.write(f"{now} {gate_mode} {count}\n")


def gate(lines: list[str]) -> int:
    gate_mode = mode()
    if gate_mode == "off":
        return 0
    found = commits_with_gaps(pushed_commits(lines))
    if not found:
        return 0
    write_log(gate_mode, len(found))
    action = "push를 막습니다" if gate_mode == "enforce" else "기록만 하고 통과시킵니다(observe)"
    print(f"review-gate: 1단 리뷰나 실행 검증의 note가 모자란 커밋이 {len(found)}개 있어 {action}", file=sys.stderr)
    for sha, missing in found:
        print(f"review-gate:   {sha} 빠진 줄: {', '.join(missing)}", file=sys.stderr)
    return 1 if gate_mode == "enforce" else 0


def main(argv: list[str]) -> int:
    try:
        if len(argv) == 2 and argv[0] == "requirements":
            print("\n".join(requirements(commits_in(argv[1]))))
            return 0
        if argv:
            print("Usage: review_gate.py [requirements <커밋 범위>]", file=sys.stderr)
            return 2
        return gate(sys.stdin.read().splitlines())
    except GateError as exc:
        print(f"review-gate: 판정하지 못해 멈춥니다. {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
