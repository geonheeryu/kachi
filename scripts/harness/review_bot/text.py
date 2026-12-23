"""봇의 글에서 토큰 꼴을 가리고, 자르고, 코멘트에 적을 마크다운이나 로그의 한 줄로 바꾼다."""

from __future__ import annotations

import re

TEXT_LIMIT = 1200
SECRET_PATTERNS = (
    re.compile(r"sk-ant-[A-Za-z0-9_\-]{8,}"),
    # 앱 설치 토큰과 GITHUB_TOKEN은 ghs_<앱 ID>_<JWT> 꼴이다. JWT는 eyJ로 시작한다
    re.compile(r"gh[pousr]_(?:[A-Za-z0-9._-]*eyJ[A-Za-z0-9._-]+|[A-Za-z0-9]{20,})"),
    re.compile(r"github_pat_[A-Za-z0-9_]{20,}"),
)


def redact(text: str) -> str:
    for pattern in SECRET_PATTERNS:
        text = pattern.sub("[가림]", text)
    return text


def plain(text: str, limit: int = TEXT_LIMIT) -> str:
    """봇의 글을 토큰 꼴을 가린 한 줄로 줄인다. 마크다운으로 적을 때는 markdown을 거친다."""
    # 짝 없는 서로게이트는 UTF-8로 적지 못해 코멘트로 보낼 수 없다. ?로 바꾼다.
    return redact(" ".join(text.encode("utf-8", "replace").decode("utf-8").split()))[:limit]


def clean(text: str, limit: int = TEXT_LIMIT) -> str:
    """plain의 글에서 <와 >도 바꾼다. 마크다운을 거치지 않는 경로가 요약의 숨은 상태 주석이나 HTML로 읽히지 않는다."""
    return plain(text, limit).replace("<", "&lt;").replace(">", "&gt;")


# 맨 주소는 옆의 문자 참조까지 링크 주소로 읽혀 깨지므로 링크가 되지 않게 한다
ADDRESS = r":(?=//)|(?<=www)\."
# 문자 참조로 적을 글자. 문자 참조는 글자로만 읽혀 옆에 적은 글과 문법으로 이어지지 않는다
SYNTAX = re.compile(rf"[<>\[\]`\\$&]|{ADDRESS}", re.I)
# <code> 태그 안은 백틱 코드와 달리 강조, 멘션, 이슈 번호, 이모지, 주소 링크가 살아 있어 그 글자도 바꾼다
SYNTAX_IN_CODE = re.compile(rf"[<>\[\]`\\$&*_~@#|!:]|{ADDRESS}", re.I)
MENTION = re.compile(r"(?<![A-Za-z0-9_])@(?=[A-Za-z0-9])")
# 불렛 안에서 글의 첫머리에 오면 블록 문법으로 읽히는 것: 제목, 목록, 가로줄, 코드 블록, 번호 목록
BLOCK_START = re.compile(r"(?=[#~-]|[*+](?:\s|$)|\*{3}|_\s?_\s?_)|[0-9]+(?=[.)])")


def as_references(text: str, characters: re.Pattern[str]) -> str:
    return characters.sub(lambda match: f"&#{ord(match[0])};", text)


def outside_code(text: str) -> str:
    # 폭 없는 공백이 @와 이름 사이에 있으면 GitHub이 사용자 링크로 바꾸지 않는다
    return MENTION.sub("@&#8203;", as_references(text, SYNTAX))


def markdown(text: str) -> str:
    """plain의 글을 코멘트에 적을 마크다운 한 줄로 바꾼다. HTML, 링크, 블록 문법으로 읽히지 않고 사람을 부르지 않는다.

    백틱은 내보내지 않는다. 옆에 적은 글의 링크 문법이 백틱을 먹으면 코드의 짝이 어긋난다. 짝이 맞는 백틱은 <code> 태그로, 나머지는 문자 참조로 적는다.
    글을 자른 뒤에 부른다. 먼저 바꾸고 자르면 닫는 태그가 잘린다.
    """
    start = BLOCK_START.match(text)
    head, text = (start[0] + "\\", text[start.end():]) if start else ("", text)
    pieces = text.split("`")
    if len(pieces) % 2 == 0 or not all(piece.strip() for piece in pieces[1::2]):
        return head + outside_code(text)
    return head + "".join(
        f"<code>{as_references(piece, SYNTAX_IN_CODE)}</code>" if index % 2 else outside_code(piece)
        for index, piece in enumerate(pieces)
    )


def shorten(text: str, limit: int) -> str:
    return text if len(text) <= limit else text[:limit] + "…"


def field_text(item: dict, name: str, limit: int) -> str:
    """봇이 낸 항목의 글 하나. 넘는 글은 잘렸다는 표시를 남긴다."""
    return shorten(plain(item[name]), limit)


def log_line(text: str) -> str:
    """Actions 러너가 명령으로 읽지 않는 글. 러너는 줄 가운데의 ##[도 명령으로 읽는다."""
    return re.sub(r":(?=:)|##(?=\[)", r"\g<0> ", text)
