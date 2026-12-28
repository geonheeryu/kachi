"""GitHub API를 gh로 부르고 step의 output을 낸다.

다른 모듈은 `github_api.gh(...)`로 부른다. 이름만 가져오면 테스트가 끼운 가짜가 걸리지 않는다.
"""

from __future__ import annotations

import json
import os
import subprocess

BOT_LOGIN = "github-actions[bot]"


def gh(*args: str, stdin: str | None = None, check: bool = True, token: str | None = None) -> str:
    """token을 주면 GH_TOKEN 대신 그 토큰으로 부른다."""
    env = None if token is None else {**os.environ, "GH_TOKEN": token}
    # text=True는 본문의 \r을 \n으로 바꿔 diff의 줄을 가르고, UTF-8이 아닌 본문에서 멈춘다. 바이트로 받아 직접 읽는다.
    done = subprocess.run(["gh", "api", *args], input=None if stdin is None else stdin.encode("utf-8"), capture_output=True, env=env)
    if check and done.returncode != 0:
        raise RuntimeError(f"gh api {args[0]} 실패: {done.stderr.decode('utf-8', 'replace').strip()}")
    return done.stdout.decode("utf-8", "replace") if done.returncode == 0 else ""


def json_lines(out: str) -> list[dict]:
    """--jq '... | @json'이 한 줄에 하나씩 낸 항목."""
    # splitlines는 본문의 U+2028 같은 글자에서도 줄을 나눠 JSON을 깨뜨린다. 줄바꿈으로만 나눈다.
    return [json.loads(line) for line in out.split("\n") if line.strip()]


def issue_comments(repo: str, pr: int) -> list[dict]:
    return json_lines(gh(f"repos/{repo}/issues/{pr}/comments", "--paginate", "--jq", ".[] | @json"))


def pr_diff(repo: str, pr: int) -> str:
    return gh(f"repos/{repo}/pulls/{pr}", "-H", "Accept: application/vnd.github.diff")


def set_output(name: str, value: str) -> None:
    path = os.environ.get("GITHUB_OUTPUT")
    if path:
        with open(path, "a", encoding="utf-8") as handle:
            handle.write(f"{name}={value}\n")


def emit(name: str, value: str) -> None:
    """step의 output을 낸다. GITHUB_OUTPUT이 없으면 표준 출력에 쓴다."""
    if os.environ.get("GITHUB_OUTPUT"):
        set_output(name, value)
    else:
        print(f"{name}={value}")
