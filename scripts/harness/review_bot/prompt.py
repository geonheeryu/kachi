"""모델이 읽을 입력 파일과 시스템 프롬프트를 만든다."""

from __future__ import annotations

import json
import shutil
import subprocess
from collections.abc import Mapping
from pathlib import Path

from _utils import git_paths
from review_bot.patch import Patch, parse_paths, quote_name
from review_bot.results import RESOLVED
from review_bot.stage1 import author_comments
from review_bot.state import next_round

CHANGED_PATHS = "changed-paths.json"
CANDIDATES = "candidates.json"
# 시스템 프롬프트에 붙이는 하위 REVIEW.md의 합(바이트).
# Claude Code Review가 하위 REVIEW.md에 두는 상한이다(https://code.claude.com/docs/en/code-review-customize).
DIRECTORY_REVIEW_LIMIT = 150_000


def read_omitted(env: Mapping[str, str]) -> list[str] | None:
    """stage가 시스템 프롬프트에 붙이지 않은 하위 REVIEW.md의 경로. 읽지 못하면 None이다."""
    raw = env.get("PR_REVIEW_OMITTED", "")
    try:
        return parse_paths(raw) if raw else []
    except ValueError:
        return None


def write_input(out: Path, info: dict, comments: list[dict], state: dict | None, full: Patch, since: Patch) -> None:
    """봇과 stage가 읽을 입력 파일을 out에 쓴다. 채점 실행기(review_eval/run.py)도 부른다.

    info는 GitHub API의 PR, comments는 그 PR의 일반 코멘트, state는 이전 회차의 상태, full은 PR 전체 diff, since는 이전 회차 뒤에 바뀐 부분이다.
    """
    # PR이 같은 이름의 디렉터리를 커밋해 두었을 수 있다. 입력은 이 스크립트가 쓴 것만 남긴다.
    shutil.rmtree(out, ignore_errors=True)
    out.mkdir(parents=True)
    author = info["user"]["login"]
    (out / "pr.md").write_text(
        f"작성자: {author}\n회차: {next_round(state)}\n제목: {info.get('title', '')}\n\n{info.get('body') or ''}\n",
        encoding="utf-8",
    )
    mine = author_comments(comments, author)
    (out / "author-comments.md").write_text(
        "\n\n".join(f"## {c['created_at']}\n\n{c.get('body') or ''}" for c in mine) or "없음\n", encoding="utf-8"
    )
    # 인라인 코멘트의 주소, open_at, 확인 표시는 스크립트만 쓴다
    carried = [
        {key: value for key, value in f.items() if key not in ("url", "open_at", "confirm_mark", "confirm_note")}
        for f in (state or {}).get("findings", []) if f.get("status") != RESOLVED
    ]
    (out / "previous.json").write_text(json.dumps(carried, ensure_ascii=False, indent=2), encoding="utf-8")
    (out / "diff.patch").write_text(full.unquoted(), encoding="utf-8")
    # diff.patch는 경로의 따옴표를 푼 글이라 다시 읽으면 경로가 달라질 수 있어 stage에는 목록을 따로 넘긴다.
    # UTF-8이 아닌 바이트는 짝 없는 서로게이트로 남아 있어 ASCII 이스케이프로만 적을 수 있다.
    (out / CHANGED_PATHS).write_text(json.dumps(sorted(full.paths)), encoding="ascii")
    if since.files:
        (out / "diff-since-last.patch").write_text(since.unquoted(), encoding="utf-8")


def file_at(ref: str, path: str) -> bytes:
    done = subprocess.run(["git", "show", f"{ref}:{path}".encode("utf-8", "surrogateescape")], capture_output=True)
    if done.returncode != 0:
        raise RuntimeError(f"{ref}의 {quote_name(path)}를 읽지 못했다: {done.stderr.decode('utf-8', 'replace').strip()}")
    return done.stdout


def directory_reviews(ref: str, changed: list[str]) -> list[str]:
    """바뀐 파일의 상위 디렉터리(루트 제외)에 있는 REVIEW.md 가운데 ref 커밋에 있는 것. 얕은 디렉터리부터, 같은 깊이면 경로 순서다."""
    committed = set(git_paths("ls-tree", "-r", "--full-tree", "--name-only", ref, cwd=Path.cwd()))
    found = set()
    for path in changed:
        parts = path.split("/")
        for depth in range(1, len(parts)):
            review = "/".join([*parts[:depth], "REVIEW.md"])
            # git_paths는 UTF-8이 아닌 바이트를 \xe9 꼴로 적는다. 같은 표기로 바꿔 비교한다
            if review.encode("utf-8", "surrogateescape").decode("utf-8", "backslashreplace") in committed:
                found.add(review)
    return sorted(found, key=lambda review: (review.count("/"), review))


def system_prompt(prompt_files: tuple[str, ...], ref: str, changed: list[str]) -> tuple[bytes, list[str]]:
    """단계의 시스템 프롬프트와, 상한을 넘겨 붙이지 않은 하위 REVIEW.md의 경로."""
    parts = [file_at(ref, path) for path in prompt_files]
    omitted, size = [], 0
    for path in directory_reviews(ref, changed):
        text = file_at(ref, path)
        if size + len(text) > DIRECTORY_REVIEW_LIMIT:
            omitted.append(path)
            continue
        size += len(text)
        parts += [f"# {quote_name(path)}".encode(), text]
    return b"\n\n".join(parts), omitted
