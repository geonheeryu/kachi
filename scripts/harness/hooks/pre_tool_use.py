#!/usr/bin/env python3
"""PreToolUse 훅. 저장소 규약을 도구 호출 시점에 차단하거나 사용자 확인으로 넘긴다.

stdin으로 Claude Code 훅 JSON(tool_name, tool_input, cwd)을 받는다.
차단이면 사유를 stderr에 쓰고 exit 2(권한 모드와 무관). 확인이면 표준 출력에 permissionDecision "ask" JSON 하나만 쓰고 exit 0.
훅 자체의 설정 오류는 exit 1(비차단, 메시지만 표시).

항상 차단:
  - check_human_only의 명령                   PR 병합, LEASE에 맞지 않는 강제 push, main을 적은 push, --no-verify. 병합은 사람만 한다
  - harness.json frozen_paths 안의 파일 편집   고치는 파일이 든 작업 트리 기준. 러너 세션이면 phase의 unfreeze는 허용
감독 세션에서는 권한 모드와 무관하게 사용자 확인, 러너 세션에서는 차단:
  - DESTRUCTIVE_GIT의 명령                    미커밋 작업을 지우는 명령
  - CONFIRM의 명령                            core.hooksPath, kachi.reviewGate를 쓰거나 지우는 git config
  명령 글 전체를 정규식으로 보므로 글자만 든 명령도 걸린다. 그 값은 확인 한 번이다.
러너 세션(HARNESS_HEADLESS=1)에서만 차단:
  - git commit, git push                     세션은 커밋하지 않고 러너가 커밋한다
  - phase scope 밖 파일 편집(저장소 밖 포함)
감독 세션은 기능 브랜치의 커밋·push·PR 생성을 pr-review 스킬의 흐름 안에서 승인 없이 한다(AGENTS.md).
Bash의 리다이렉트·sed -i 쓰기는 보지 않는다. 그 백스톱은 러너의 사후 검사다.
"""

from __future__ import annotations

import json
import os
import re
import subprocess
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from _utils import HarnessError, find_project_root, load_config  # noqa: E402
from scope_check import current_phase, path_under, relative_to_root  # noqa: E402

EDIT_TOOLS = {"Edit", "Write", "MultiEdit", "NotebookEdit"}

# (정규식, 사유). 명령 문자열 전체를 대상으로 하므로 `cd x && git commit`도 잡는다.
RUNNER_ONLY_GIT = [
    (re.compile(r"\bgit\s+(?:-C\s+\S+\s+)?(?:\S+\s+)*?commit(?![\w-])"), "git commit: 러너 세션은 커밋하지 않습니다. 러너가 phase 끝에 커밋합니다"),
    (re.compile(r"\bgit\s+(?:-C\s+\S+\s+)?(?:\S+\s+)*?push(?![\w-])"), "git push: 러너 세션은 push하지 않습니다"),
]
DESTRUCTIVE_GIT = [
    (re.compile(r"\bgit\s+(?:-C\s+\S+\s+)?reset\s+(?:\S+\s+)*--hard\b"), "git reset --hard: 미커밋 작업을 지웁니다"),
    (re.compile(r"\bgit\s+(?:-C\s+\S+\s+)?clean\s+(?:\S+\s+)*-\S*[fdx]"), "git clean: 미추적 파일을 지웁니다"),
    (re.compile(r"\bgit\s+(?:-C\s+\S+\s+)?stash\b(?!\s+(?:list|show)\b)"), "git stash: 워킹트리를 비웁니다"),
    (re.compile(r"\bgit\s+(?:-C\s+\S+\s+)?checkout\s+(?:\S+\s+)*--\s"), "git checkout -- <path>: 미커밋 변경을 덮어씁니다"),
    (re.compile(r"\bgit\s+(?:-C\s+\S+\s+)?restore\b"), "git restore: 미커밋 변경을 덮어씁니다"),
]
# git과 하위 명령 사이에는 전역 옵션만 허용한다. 커밋 메시지 안의 단어 push를 명령으로 읽지 않기 위해서다.
GIT = r"\bgit(?:\s+(?:-[Cc]\s+\S+|--[\w-]+(?:=\S+)?))*\s+"
GIT_PUSH = re.compile(GIT + r"push(?![\w-])")
GIT_COMMIT = re.compile(GIT + r"commit(?![\w-])")
TOKEN_EDGE = "'\"(){}`"
SEGMENT = re.compile(r"[;&|\n]+")
MAIN_REFS = {"main", "heads/main", "refs/heads/main"}
# 허용하는 강제 push의 형식. 덮을 브랜치의 전체 이름과 원격 커밋을 글자로 적는다.
# refs/heads/를 뺀 이름은 같은 이름의 태그에도 맞는다.
# sha가 없으면 git은 원격 추적 브랜치를 기준으로 삼고, 그 값은 clone을 함께 쓰는 다른 세션의 fetch로 바뀐다.
LEASE = re.compile(r"--force-with-lease=(refs/heads/[\w./-]+):[0-9a-f]{40}")
HUMAN_ONLY = [
    (re.compile(r"\bgh\b[^;&|\n]*\bpr\s+merge\b"), "gh pr merge: 병합은 사용자만 합니다"),
    (re.compile(r"\bgh\b[^;&|\n]*\bstack\s+merge\b"), "gh stack merge: 병합은 사용자만 합니다"),
    (re.compile(r"\bpulls/[^/\s]+/merge\b"), "pulls/<번호>/merge API: 병합은 사용자만 합니다"),
    (re.compile(r"\b(?:mergePullRequest|enablePullRequestAutoMerge)\b"), "병합 GraphQL mutation: 병합은 사용자만 합니다"),
    (re.compile(r"\brepos/[^/\s]+/[^/\s]+/merges\b"), "merges API: 병합은 사용자만 합니다"),
    (re.compile(r"\bgit/refs/heads/main\b"), "git/refs/heads/main API: main에는 직접 쓰지 않습니다"),
]
# kachi.reviewGate는 값을 쓰거나 지우는 git config만 잡는다. 읽기(--get, get, 값 없는 조회)와 검색은 잡지 않는다.
GIT_CONFIG = GIT + r"config\s+"
CONFIG_OPTIONS = r"(?:(?:-f|--file|--type)\s+\S+\s+|-\S+\s+)*"
GATE_KEY = r"['\"]?kachi\.reviewGate['\"]?"
GATE_REASON = "kachi.reviewGate: push 전 1단 리뷰 확인을 끄거나 바꿉니다"
CONFIRM = [
    (re.compile(r"\bcore\.hooksPath\b"), "core.hooksPath: pre-commit과 pre-push 검사를 건너뜁니다"),
    (
        re.compile(
            GIT_CONFIG + r"(?!" + CONFIG_OPTIONS + r"(?:--get\S*|get)\s)" + CONFIG_OPTIONS + r"(?:set\s+" + CONFIG_OPTIONS + r")?"
            + GATE_KEY + r"[ \t]+(?!\d*[<>])[^\s;&|)]", re.I,
        ),
        GATE_REASON,
    ),
    (re.compile(GIT_CONFIG + r"(?=[^;&|\n]*\bunset\b)" + CONFIG_OPTIONS + r"(?:unset\s+" + CONFIG_OPTIONS + r")?" + GATE_KEY, re.I), GATE_REASON),
]


def project_root(payload: dict) -> Path:
    configured = os.environ.get("CLAUDE_PROJECT_DIR")
    if configured:
        return Path(configured).resolve()
    return find_project_root(Path(payload.get("cwd") or Path.cwd()))


def is_runner_session() -> bool:
    return os.environ.get("HARNESS_HEADLESS") == "1"


def check_push(args: str) -> str | None:
    """push 명령 하나의 인자를 본다. 뒤에 이어진 다른 명령의 인자는 넘어오지 않는다."""
    for raw in args.split():
        token = re.split(r"[<>]", raw, maxsplit=1)[0].strip(TOKEN_EDGE)
        lease = LEASE.fullmatch(token)
        if lease and lease[1] not in MAIN_REFS:
            continue
        if token.startswith("--force-with-lease"):
            return f"git push {token}: 기능 브랜치와 덮을 원격 커밋을 적은 --force-with-lease=refs/heads/<브랜치>:<40자 sha>만 됩니다"
        if token.startswith("--force") or token in ("--mirror", "--all"):
            return f"git push {token}: 원격 이력이나 다른 브랜치를 덮어씁니다"
        if token.startswith("+") or (re.fullmatch(r"-[a-zA-Z]+", token) and "f" in token):
            return "강제 push: 원격 이력을 덮어씁니다"
        if token in MAIN_REFS or token.rsplit(":", 1)[-1] in MAIN_REFS:
            return "main으로의 push: main에는 직접 push하지 않습니다"
    return None


def check_human_only(command: str) -> str | None:
    for pattern, reason in HUMAN_ONLY:
        if pattern.search(command):
            return reason
    segments = [s.strip() for s in SEGMENT.split(command)]
    pushes = [m for m in (GIT_PUSH.search(s) for s in segments) if m]
    for segment in segments:
        commit = GIT_COMMIT.search(segment)
        if "--no-verify" in segment and (GIT_PUSH.search(segment) or commit):
            return "--no-verify: pre-commit과 pre-push 검사를 건너뜁니다"
        # commit의 -n은 --no-verify의 단축 꼴이다. 메시지(-m 뒤)는 보지 않는다.
        for token in segment[commit.end():].split() if commit else ():
            short = re.fullmatch(r"-[a-zA-Z]+", token)
            if short and "n" in token:
                return "git commit -n: --no-verify와 같습니다. pre-commit 검사를 건너뜁니다"
            if (short and re.search(r"[mF]", token)) or token.startswith(("--message", "--file")):
                break
    for match in pushes:
        reason = check_push(match.string[match.end():])
        if reason:
            return reason
    return None


def check_bash(command: str) -> tuple[str, str] | None:
    """(결정, 사유)를 돌려준다. 결정은 "deny" 또는 "ask"다. 두 단에 모두 걸리면 차단이므로 차단 단을 먼저 본다."""
    runner = is_runner_session()
    for pattern, reason in RUNNER_ONLY_GIT if runner else []:
        if pattern.search(command):
            return "deny", reason
    reason = check_human_only(command)
    if reason:
        return "deny", reason
    for pattern, reason in DESTRUCTIVE_GIT + CONFIRM:
        if pattern.search(command):
            return ("deny" if runner else "ask"), reason
    return None


def worktree_of(path: Path, root: Path) -> Path:
    """path가 든 작업 트리. root와 같은 저장소의 작업 트리가 아니면 root다."""
    def rev_parse(option: str, cwd: Path) -> str:
        try:
            result = subprocess.run(["git", "rev-parse", "--path-format=absolute", option], cwd=str(cwd), capture_output=True, text=True)
        except (OSError, ValueError):
            return ""
        return result.stdout.strip()

    folder = next(p for p in path.parents if p.is_dir())
    common = rev_parse("--git-common-dir", folder)
    if not common or common != rev_parse("--git-common-dir", root):
        return root
    return Path(rev_parse("--show-toplevel", folder) or root)


def check_edit(root: Path, payload: dict) -> str | None:
    tool_input = payload.get("tool_input") or {}
    raw = tool_input.get("file_path") or tool_input.get("notebook_path")
    if not raw:
        return None
    phase = current_phase(root)
    cwd = Path(payload.get("cwd") or root)
    rel = relative_to_root(root, raw, cwd)

    # 러너 세션이 다른 작업 트리의 설정 오류(exit 1)로 아래의 scope 차단을 건너뛰지 않게 하는 기준
    tree = root if is_runner_session() else worktree_of((cwd / raw).resolve(), root)
    path = relative_to_root(tree, raw, cwd)
    if path is not None:
        frozen = [p for p in load_config(tree).get("frozen_paths", []) if phase is None or p not in phase.unfreeze]
        if path_under(path, frozen):
            return f"동결 경로입니다: {path}. {tree}의 harness.json frozen_paths에 있습니다"

    if phase is not None:
        if rel is None:
            return f"저장소 밖 경로입니다: {raw}. phase {phase.id}의 scope는 {phase.scope}입니다"
        if not path_under(rel, phase.scope):
            return f"phase {phase.id} scope 밖 경로입니다: {rel}. 허용 scope: {phase.scope}. 필요하면 phase 파일과 index.json의 scope를 먼저 고쳐야 합니다"
    return None


def main() -> None:
    try:
        # 바이트로 읽는다. 글로 읽으면 표준 입력 인코딩이 UTF-8이 아닐 때 한글이 든 payload에서 예외로 끝난다.
        payload = json.loads(sys.stdin.buffer.read() or b"{}")
    except ValueError:
        sys.exit(0)
    tool = payload.get("tool_name", "")
    try:
        if tool == "Bash":
            command = (payload.get("tool_input") or {}).get("command", "")
            verdict = check_bash(command)
        elif tool in EDIT_TOOLS:
            reason = check_edit(project_root(payload), payload)
            verdict = ("deny", reason) if reason else None
        else:
            verdict = None
    except HarnessError as exc:
        print(f"pre_tool_use 훅 설정 오류(차단하지 않음): {exc}", file=sys.stderr)
        sys.exit(1)
    if verdict is None:
        return
    decision, reason = verdict
    if decision == "ask":
        # 표준 출력에는 이 JSON 하나만, ASCII로 쓴다. 형식에 맞지 않거나 인코딩 예외로 exit 1이 되면 Claude Code가 호출을 그대로 진행시킨다.
        output = {"hookEventName": "PreToolUse", "permissionDecision": "ask", "permissionDecisionReason": reason}
        print(json.dumps({"hookSpecificOutput": output}))
        return
    print(f"훅이 차단했습니다. {reason}", file=sys.stderr)
    sys.exit(2)


if __name__ == "__main__":
    main()
