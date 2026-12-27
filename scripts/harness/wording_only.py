#!/usr/bin/env python3
"""PR이 바꾼 파일마다 Kotlin의 주석과 `@DisplayName`의 이름만 바뀌었는지 판정한다.

주석과 이름을 뺀 나머지 글을 줄마다 그대로 비교한다. 들여쓰기는 비교하고, 여러 줄 문자열 밖의 빈 줄과 줄 끝 공백은 비교하지 않는다.
내용을 고친 일반 파일(모드 100644)인 `.kt`만 "같음"이 될 수 있다. 코드와 주석을 확실하게 나눌 수 없는 글은 "다름"이다.
이름은 `src/test/` 아래에서 `org.junit.jupiter.api.DisplayName`을 import한 파일의, `$`가 없는 한 줄 문자열만 뺀다.
이름으로 테스트의 순서나 값을 정하는 파일에서는 이름도 코드처럼 비교한다.
도구가 읽는 지시가 든 주석은 빼지 않고 코드처럼 비교한다.

Usage: python3 scripts/harness/wording_only.py --base REF --head REF [--root PATH]
비교하는 두 커밋은 base와 head의 공통 조상, 그리고 head다.
exit 0 바뀐 파일이 모두 같음, 1 다른 파일이 있거나 바뀐 파일이 없음, 2 판정하지 못함(git 실패, 공통 조상이 둘 이상)
"""
from __future__ import annotations

import argparse
import re
import subprocess
import sys
import unicodedata
from pathlib import Path
from typing import NamedTuple

from _utils import HarnessError, git, git_paths

REGULAR_FILE = "100644"
CHANGED_CODE = "코드가 다름"
DISPLAY_NAME_IMPORT = re.compile(r"^import org\.junit\.jupiter\.api\.DisplayName$", re.MULTILINE)
TEST_SOURCE = re.compile(r"(?:^|/)src/test/")
DISPLAY_NAME = re.compile(r"(?:^|\s)@DisplayName\($")
# 테스트 이름을 읽는 JUnit 타입과, JUnit의 DisplayName을 가리는 선언
NAME_READER = re.compile(r"\b(?:MethodOrderer|ClassOrderer|TestInfo|DisplayNameGenerator)\b|\bclass\s+DisplayName\b")
CHAR_LITERAL = re.compile(r"'(?:[^'\\\n]|\\u[0-9a-fA-F]{4}|\\[^\n])'")
COMMENT_EDGE = re.compile(r"/\*|\*/")
BACKTICK_NAME = re.compile(r"`[^`\n]+`")
DOLLAR_STRING = re.compile(r'\$+"')
# 주석으로 적는 IDE, 포매터, 정적 분석 도구의 지시
DIRECTIVE = re.compile(r"noinspection|ktlint|detekt|spotless|NOSONAR|@formatter\s*:|@Suppress|\blanguage\s*=", re.IGNORECASE)
# 줄바꿈으로 읽히거나 화면에 보이지 않거나 글자의 방향을 바꾸는 문자의 유니코드 분류
UNREADABLE_CATEGORIES = {"Cc", "Cf", "Cn", "Co", "Cs", "Zl", "Zp"}
# 뺀 이름의 자리. NUL이 든 파일은 읽지 않으므로 원문과 겹치지 않는다
NAME_SLOT = "\0"


class Unreadable(Exception):
    """코드와 주석을 확실하게 나눌 수 없는 글."""


class Comment(NamedTuple):
    start: int
    end: int
    block: bool


class Scan(NamedTuple):
    comments: list[Comment]
    strings: list[tuple[int, int]]
    names: list[tuple[int, int]]


class Verdict(NamedTuple):
    path: str
    same: bool
    reason: str = ""


def scan(text: str) -> Scan:
    """주석, 문자열, `@DisplayName`에 든 이름의 위치를 찾는다."""
    if text.startswith("#!"):
        raise Unreadable("#!로 시작하는 줄")
    found = Scan([], [], [])
    at, size = 0, len(text)
    while at < size:
        if text.startswith("//", at):
            end = text.find("\n", at)
            end = size if end < 0 else end
            found.comments.append(Comment(at, end, block=False))
        elif text.startswith("/*", at):
            end = block_comment_end(text, at)
            found.comments.append(Comment(at, end, block=True))
        elif text.startswith("$$", at) and DOLLAR_STRING.match(text, at):
            raise Unreadable("$를 여럿 붙인 문자열")
        elif text[at] == '"':
            end = string_end(text, at)
            found.strings.append((at, end))
            if is_display_name(text, at, end):
                found.names.append((at, end))
        elif text[at] == "'":
            end = matched_end(CHAR_LITERAL, text, at, "문자 리터럴")
        elif text[at] == "`":
            end = matched_end(BACKTICK_NAME, text, at, "백틱 이름")
        else:
            end = at + 1
        at = end
    return found


def matched_end(pattern: re.Pattern, text: str, start: int, what: str) -> int:
    match = pattern.match(text, start)
    if not match:
        raise Unreadable(f"끝을 찾지 못한 {what}")
    return match.end()


def block_comment_end(text: str, start: int) -> int:
    depth, at = 1, start + 2
    while depth:
        token = COMMENT_EDGE.search(text, at)
        if not token:
            raise Unreadable("끝나지 않은 주석")
        depth += 1 if token.group() == "/*" else -1
        at = token.end()
    return at


def string_end(text: str, start: int) -> int:
    quote = '"""' if text.startswith('"""', start) else '"'
    at, size = start + len(quote), len(text)
    while at < size:
        if text.startswith("$`", at):
            raise Unreadable("문자열 안의 $와 백틱")
        if text.startswith("${", at):
            at = template_end(text, at)
        elif quote == '"' and text[at] == "\\" and text[at + 1:at + 2] != "\n":
            at += 2
        elif quote == '"' and text[at] in "\\\n":
            raise Unreadable("끝나지 않은 문자열")
        elif text.startswith(quote, at):
            at += len(quote)
            while quote == '"""' and text.startswith('"', at):
                at += 1
            return at
        else:
            at += 1
    raise Unreadable("끝나지 않은 문자열")


def template_end(text: str, start: int) -> int:
    """문자열 안의 `${`에서 시작하는 식의 끝을 찾는다."""
    depth, at = 1, start + 2
    while depth:
        if at >= len(text):
            raise Unreadable("끝나지 않은 식")
        if text.startswith(("//", "/*"), at):
            raise Unreadable("식 안의 주석")
        if text[at] in "'`" or DOLLAR_STRING.match(text, at):
            raise Unreadable("식 안의 문자 리터럴, 백틱, $ 문자열")
        if text[at] == '"':
            at = string_end(text, at)
            continue
        depth += {"{": 1, "}": -1}.get(text[at], 0)
        at += 1
    return at


def is_display_name(text: str, start: int, end: int) -> bool:
    before = text[text.rfind("\n", 0, start) + 1:start]
    value = text[start:end]
    return bool(DISPLAY_NAME.search(before)) and text.startswith(")", end) and "\n" not in value and "$" not in value


def imports_display_name(text: str, found: Scan) -> bool:
    outside = [(comment.start, comment.end) for comment in found.comments] + found.strings
    return any(not any(start <= match.start() < end for start, end in outside) for match in DISPLAY_NAME_IMPORT.finditer(text))


def shares_line_with_code(text: str, comment: Comment) -> bool:
    line_start = text.rfind("\n", 0, comment.start) + 1
    line_end = text.find("\n", comment.end)
    after = text[comment.end:] if line_end < 0 else text[comment.end:line_end]
    return bool(text[line_start:comment.start].strip() or after.strip())


def code_lines(path: str, text: str) -> list[str]:
    """주석과 테스트 이름을 뺀 코드의 줄."""
    unreadable = {char for char in set(text) - {"\n", "\t"} if unicodedata.category(char) in UNREADABLE_CATEGORIES}
    if unreadable:
        raise Unreadable("제어 문자 " + ", ".join(f"U+{ord(char):04X}" for char in sorted(unreadable)))
    found = scan(text)
    if any(comment.block and shares_line_with_code(text, comment) for comment in found.comments):
        raise Unreadable("코드와 같은 줄의 블록 주석")
    directives = [text[comment.start:comment.end] for comment in found.comments if DIRECTIVE.search(text[comment.start:comment.end])]
    cuts = [(comment.start, comment.end, "") for comment in found.comments if not DIRECTIVE.search(text[comment.start:comment.end])]
    if TEST_SOURCE.search(path) and imports_display_name(text, found) and not NAME_READER.search(text):
        cuts += [(start, end, NAME_SLOT) for start, end in found.names]
    kept, at = [], 0
    for start, end, slot in sorted(cuts):
        kept += [text[at:start], slot]
        at = end
    rest = "".join(kept) + text[at:]
    again = scan(rest)
    if [rest[comment.start:comment.end] for comment in again.comments] != directives:
        raise Unreadable("주석을 뺀 자리에 생긴 새 주석")
    # 여러 줄 문자열에서는 빈 줄과 줄 끝 공백도 값이다
    literal = {line for start, end in again.strings if "\n" in rest[start:end] for line in range(rest.count("\n", 0, start), rest.count("\n", 0, end) + 1)}
    return [line if number in literal else line.rstrip(" \t") for number, line in enumerate(rest.split("\n")) if number in literal or line.strip(" \t")]


def compare(path: str, old: bytes, new: bytes) -> Verdict:
    try:
        same = code_lines(path, old.decode("utf-8")) == code_lines(path, new.decode("utf-8"))
    except UnicodeDecodeError:
        return Verdict(path, False, "읽지 못함: UTF-8이 아님")
    except Unreadable as exc:
        return Verdict(path, False, f"읽지 못함: {exc}")
    except RecursionError:
        return Verdict(path, False, "읽지 못함: 너무 깊은 문자열 템플릿")
    return Verdict(path, same, "" if same else CHANGED_CODE)


def read_blob(root: Path, blob: str) -> bytes:
    done = subprocess.run(["git", "cat-file", "blob", blob], cwd=str(root), capture_output=True)
    if done.returncode != 0:
        raise HarnessError(f"git cat-file 실패({done.returncode}): {done.stderr.decode('utf-8', 'replace').strip()}")
    return done.stdout


def common_ancestor(root: Path, base: str, head: str) -> str:
    """두 커밋의 공통 조상. 둘 이상이면 git이 고른 하나와만 비교해 되돌아간 코드를 놓칠 수 있어 예외를 던진다."""
    ancestors = git("merge-base", "--all", base, head, cwd=root).stdout.split()
    if len(ancestors) != 1:
        raise HarnessError(f"공통 조상이 {len(ancestors)}개: {base}, {head}")
    return ancestors[0]


def judge(root: Path, base: str, head: str) -> list[Verdict]:
    fields = git_paths("diff", "--raw", "--no-abbrev", "--ignore-submodules=none", common_ancestor(root, base, head), head, "--", cwd=root)
    return [judge_file(root, meta, path) for meta, path in zip(fields[::2], fields[1::2], strict=True)]


def judge_file(root: Path, meta: str, path: str) -> Verdict:
    old_mode, new_mode, old_blob, new_blob, status = meta.removeprefix(":").split(" ")
    if status != "M":
        return Verdict(path, False, "파일을 더하거나 지우거나 종류를 바꿈")
    if (old_mode, new_mode) != (REGULAR_FILE, REGULAR_FILE):
        return Verdict(path, False, "일반 파일이 아니거나 권한을 바꿈")
    if not path.endswith(".kt"):
        return Verdict(path, False, "Kotlin 파일이 아님")
    return compare(path, read_blob(root, old_blob), read_blob(root, new_blob))


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--base", required=True)
    parser.add_argument("--head", required=True)
    parser.add_argument("--root", type=Path, default=Path.cwd())
    args = parser.parse_args(argv)
    try:
        verdicts = judge(args.root, args.base, args.head)
    except HarnessError as exc:
        print(f"판정하지 못함: {exc}", file=sys.stderr)
        return 2
    for verdict in verdicts:
        name = " ".join(verdict.path.splitlines())
        print(f"같음 {name}" if verdict.same else f"다름 {name} ({verdict.reason})")
    print(f"바뀐 파일 {len(verdicts)}개, 주석과 테스트 이름만 바뀐 파일 {sum(verdict.same for verdict in verdicts)}개")
    return 0 if verdicts and all(verdict.same for verdict in verdicts) else 1


if __name__ == "__main__":
    sys.exit(main())
