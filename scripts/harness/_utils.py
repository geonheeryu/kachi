"""하네스 스크립트가 공유하는 설정 읽기, git 호출, 파일 입출력.

프로젝트에는 scripts/harness/ 아래로 복사된다. 표준 라이브러리만 쓴다.
"""

from __future__ import annotations

import json
import os
import subprocess
import sys
from pathlib import Path

CONFIG_NAME = "harness.json"


class HarnessError(Exception):
    """사용자에게 그대로 보여 줄 실패 사유."""


def find_project_root(start: Path | None = None) -> Path:
    """.git(디렉터리 또는 worktree 파일)이 있는 곳까지 위로 올라간다."""
    current = (start or Path.cwd()).resolve()
    while True:
        if (current / ".git").exists():
            return current
        if current == current.parent:
            raise HarnessError(".git이 있는 디렉터리 안에서 실행하거나 --root를 넘기세요")
        current = current.parent


def load_config(root: Path) -> dict:
    path = root / CONFIG_NAME
    if not path.exists():
        raise HarnessError(f"{CONFIG_NAME}을 프로젝트 루트에 만드세요: {path}")
    try:
        config = json.loads(path.read_text())
    except json.JSONDecodeError as exc:
        raise HarnessError(f"{CONFIG_NAME}의 JSON 오류를 고치세요: {exc}") from exc
    for key in ("project", "verify", "preflight", "docs"):
        if key not in config:
            raise HarnessError(f"{CONFIG_NAME}에 '{key}' 키를 넣으세요")
    config.setdefault("frozen_paths", [])
    config["docs"].setdefault("allowlist", "scripts/doc-paths.json")
    return config


def git(*args: str, cwd: Path, check: bool = True) -> subprocess.CompletedProcess:
    """git을 실행한다. check=True면 실패를 HarnessError로 올린다."""
    result = subprocess.run(["git", *args], cwd=str(cwd), capture_output=True, text=True)
    if check and result.returncode != 0:
        raise HarnessError(f"git {' '.join(args)} 실패({result.returncode}): {result.stderr.strip()}")
    return result


def git_paths(*args: str, cwd: Path) -> list[str]:
    """경로 목록을 내는 git 명령(ls-files, diff --name-only)을 돌려 경로를 읽는다. git이 낸 경로는 이 함수로만 읽는다.

    줄로 나눠 읽으면 틀린다. git은 한글, 탭, 따옴표가 든 경로를 "\\355\\225\\234" 꼴로 바꿔 적고(core.quotePath) 경로에는 줄바꿈도 들 수 있다.
    -z로 받으면 경로를 바꾸지 않고 NUL로 나눠 준다. 이름을 바꾼 파일은 짝짓지 않고 옛 경로와 새 경로를 따로 받는다.
    UTF-8이 아닌 바이트는 \\xe9 꼴의 글자로 적는다. 그래야 경로를 출력하거나 파일에 쓰는 곳이 예외로 끝나지 않는다.
    """
    command = ["git", "-c", "diff.renames=false", args[0], "-z", *args[1:]]
    done = subprocess.run(command, cwd=str(cwd), capture_output=True)
    if done.returncode != 0:
        raise HarnessError(f"git {' '.join(args)} 실패({done.returncode}): {done.stderr.decode('utf-8', 'replace').strip()}")
    return [path.decode("utf-8", "backslashreplace") for path in done.stdout.split(b"\0") if path]


def run_shell(command: str, cwd: Path, env: dict | None = None) -> subprocess.CompletedProcess:
    """harness.json의 verify 명령처럼 사람이 쓴 한 줄 명령을 실행한다."""
    merged = {**os.environ, **(env or {})}
    return subprocess.run(command, shell=True, cwd=str(cwd), capture_output=True, text=True, env=merged)


def fail(message: str, code: int = 1) -> None:
    print(message, file=sys.stderr)
    sys.exit(code)
