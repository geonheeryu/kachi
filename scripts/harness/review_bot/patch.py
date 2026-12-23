"""git이 적은 diff와 경로를 읽고, 경로를 코멘트와 파일에 적을 표기로 바꾼다."""

from __future__ import annotations

import json
import re
import sys
from collections.abc import Set
from dataclasses import dataclass

import github_api
from review_bot.text import clean, redact

PATH_LIMIT = 300


class PatchError(ValueError):
    """diff가 git이 쓰는 patch 형식이 아니다."""


# git이 따옴표 안에서 역슬래시 뒤에 적는 글자와 그 바이트. 그 밖의 바이트는 \355처럼 8진수 세 자리로 적는다(git-config(1) core.quotePath).
C_ESCAPES = {"a": 7, "b": 8, "t": 9, "n": 10, "v": 11, "f": 12, "r": 13, '"': 34, "\\": 92}
ESCAPE = rf"\\(?:([0-3][0-7]{{2}})|([{re.escape(''.join(C_ESCAPES))}]))"
QUOTED_NAME = re.compile(rf'"(?:[^"\\\n]|{ESCAPE})*"')
MOVED_NAME = re.compile(r"^(?:rename|copy) (from|to) (.+)$", re.M)
FILE_START = re.compile(r"^(?=diff --git )", re.M)
NOT_UTF8 = re.compile(r"[\ud800-\udfff]")
# 한 줄에 그대로 적지 못하는 글자: 제어 문자, 따옴표, 역슬래시, 줄 구분 문자와 UTF-8이 아닌 바이트(surrogateescape)
LINE_BREAKERS = r'\x00-\x1f\x7f-\x9f"\\\u2028\u2029\udc80-\udcff'
NEEDS_QUOTES = re.compile(f"[{LINE_BREAKERS}]")
# 요약에 적을 때는 HTML과 마크다운 코드 표기로 읽히는 글자도 표기로 바꾼다. 경로가 숨은 주석을 열거나 코드 표기를 끊지 못한다.
NEEDS_QUOTES_IN_SUMMARY = re.compile(f"[{LINE_BREAKERS}<>`]")


def escaped_byte(escape: re.Match[bytes]) -> bytes:
    octal, letter = escape.groups()
    return bytes([int(octal, 8) if octal else C_ESCAPES[letter.decode()]])


def unquote_name(name: str) -> str:
    """git이 적은 이름(따옴표로 감쌌거나 그대로)을 실제 글자로 바꾼다. UTF-8이 아닌 바이트는 surrogateescape로 남긴다."""
    if not name.startswith('"'):
        return name
    if not QUOTED_NAME.fullmatch(name):
        raise PatchError(f"따옴표로 감싼 이름을 읽지 못했다: {name[:200]!r}")
    # 8진수 표기는 글자가 아니라 UTF-8 바이트 하나를 가리킨다. 바이트로 바꿔 놓고 한 번에 글자로 읽는다.
    raw = re.sub(ESCAPE.encode(), escaped_byte, name[1:-1].encode("utf-8", "surrogateescape"))
    return raw.decode("utf-8", "surrogateescape")


def quote_name(path: str, unsafe: re.Pattern[str] = NEEDS_QUOTES) -> str:
    """경로를 한 줄에 적는 표기로 바꾼다. unquote_name이 되돌린다.

    unsafe의 글자가 없으면 그대로다. 있으면 git처럼 따옴표로 감싸고 그 글자만 \\t 같은 표기나 8진수 바이트로 적는다.
    """
    if not unsafe.search(path):
        return path
    letters = {chr(byte): letter for letter, byte in C_ESCAPES.items()}

    def written(char: re.Match[str]) -> str:
        if char[0] in letters:
            return "\\" + letters[char[0]]
        return "".join(f"\\{byte:03o}" for byte in char[0].encode("utf-8", "surrogateescape"))

    return '"' + unsafe.sub(written, path) + '"'


def header_paths(header: str) -> tuple[str, str]:
    """파일 머리에 적힌 옛 경로와 새 경로.

    이름을 바꾸거나 복사한 파일은 rename·copy 줄에서 읽는다. 그 밖의 파일은 diff --git 줄의 두 이름이 같으므로(git-diff(1))
    줄의 가운데에서 가른다. 따옴표 없는 경로에 " b/"가 들 수 있어 빈칸으로는 가르지 못한다.
    """
    moved = dict(MOVED_NAME.findall(header))
    if moved.keys() == {"from", "to"}:
        return unquote_name(moved["from"]), unquote_name(moved["to"])
    names = header.split("\n", 1)[0].removeprefix("diff --git ")
    middle = len(names) // 2
    old, new = unquote_name(names[:middle]), unquote_name(names[middle + 1:])
    if moved or names[middle:middle + 1] != " " or not old.startswith("a/") or new != "b/" + old[2:]:
        raise PatchError(f"diff --git 줄에서 경로를 읽지 못했다: {names[:200]!r}")
    return old[2:], new[2:]


@dataclass(frozen=True)
class FilePatch:
    """diff에서 파일 하나의 절. header는 diff --git 줄부터 첫 @@ 줄 앞까지, hunks는 그 뒤다."""

    old_path: str
    new_path: str
    header: str
    hunks: str

    @classmethod
    def parse(cls, section: str) -> FilePatch:
        head, found, rest = section.partition("\n@@")
        header, hunks = (head + "\n", "@@" + rest) if found else (head, "")
        return cls(*header_paths(header), header, hunks)

    def touches(self, paths: Set[str]) -> bool:
        return self.old_path in paths or self.new_path in paths

    def unquoted(self) -> str:
        """머리의 경로를 quote_name의 표기로 바꾼 글. 한글은 글자로 적히고 줄을 깨는 글자가 든 경로만 따옴표로 남는다. hunks는 그대로 둔다."""
        return QUOTED_NAME.sub(lambda name: quote_name(unquote_name(name[0])), self.header) + self.hunks


@dataclass(frozen=True)
class Patch:
    """git diff 한 벌을 파일별로 읽은 것."""

    files: tuple[FilePatch, ...] = ()

    @classmethod
    def parse(cls, text: str) -> Patch:
        """읽지 못한 절이 있으면 PatchError다. 그 파일을 조용히 빼면 봇이 못 본 파일이 본 것으로 남는다."""
        preamble, *sections = FILE_START.split(text)
        if preamble.strip():
            raise PatchError(f"diff --git 줄 앞에 다른 글이 있다: {preamble[:200]!r}")
        return cls(tuple(FilePatch.parse(section) for section in sections))

    @property
    def paths(self) -> set[str]:
        """diff가 건드린 경로. 이름을 바꾼 파일은 옛 경로와 새 경로가 모두 든다."""
        return {path for file in self.files for path in (file.old_path, file.new_path)}

    def touching(self, paths: Set[str]) -> Patch:
        """paths에 있는 파일의 절만 남긴다."""
        return Patch(tuple(file for file in self.files if file.touches(paths)))

    def unquoted(self) -> str:
        """봇이 읽을 글. 봇은 여기 적힌 경로로 파일을 열고 지적의 path를 적는다."""
        return "".join(file.unquoted() for file in self.files)


def written_path(path: str, diff_paths: Set[str]) -> str:
    """지적에 적어 둘 경로. 요약, 회차 사이의 비교, 봇이 다음 회차에 여는 파일이 이 값이다.

    diff의 경로면 바꾸지 않는다. diff에 없는 경로와 코멘트에 그대로 적을 수 없는 경로(토큰 꼴, UTF-8이 아닌 글자, PATH_LIMIT보다 긴 것)는
    clean이 UTF-8이 아닌 글자를 ?로 바꾸고, 공백을 한 칸으로 줄이고, 토큰 꼴을 가리고, PATH_LIMIT에서 자르고, <와 >를 바꿔 적는다.
    """
    writable = len(path) <= PATH_LIMIT and redact(path) == path and not NOT_UTF8.search(path)
    return path if writable and path in diff_paths else clean(path, PATH_LIMIT)


def location(path: str, line: int = 0) -> str:
    """요약에 적는 지적의 위치. 경로는 quote_name의 표기로 적어 어떤 경로도 한 줄의 코드 표기 하나에 들어간다."""
    return "`" + quote_name(path, NEEDS_QUOTES_IN_SUMMARY) + (f":{line}" if line else "") + "`"


def parse_paths(text: str) -> list[str]:
    """경로 목록을 적은 JSON을 읽는다. 문자열 목록이 아니면 ValueError다."""
    paths = json.loads(text)
    if not isinstance(paths, list) or not all(isinstance(path, str) for path in paths):
        raise ValueError(f"경로 목록이 문자열 목록이 아니다: {text[:200]!r}")
    return paths


def since_patch(repo: str, state: dict | None, head: str, pr_paths: Set[str]) -> Patch:
    """이전 회차가 검토한 커밋 뒤에 바뀐 부분 가운데 PR이 바꾼 파일의 절. 이전 회차가 없거나, 비교를 받지 못하거나 읽지 못하면 비어 있다.

    비교에는 rebase로 끼어든 다른 PR의 변경도 들어 있다. pr_paths로 걸러 뺀다.
    """
    if not state or not state.get("sha"):
        return Patch()
    since = github_api.gh(f"repos/{repo}/compare/{state['sha']}...{head}", "-H", "Accept: application/vnd.github.diff", check=False)
    try:
        return Patch.parse(since).touching(pr_paths)
    except PatchError as error:
        # 비교에는 이 PR과 무관한 파일도 들어 있다. 검토를 멈추지 않고 비교하지 못한 것으로 다루면 봇은 diff.patch 전체를 본다.
        print(f"이전 회차 뒤의 diff를 읽지 못했다: {error}", file=sys.stderr)
        return Patch()
