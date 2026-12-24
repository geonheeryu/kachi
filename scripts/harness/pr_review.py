#!/usr/bin/env python3
"""PR 검토 봇(2단)의 입력을 모으고, 봇이 낸 구조화 결과를 검증해 코멘트로 쓴다.

봇은 코멘트 도구와 셸 없이 파일만 읽고 검토 결과를 JSON으로 출력한다. 회차, 지적 번호, 판정, 게시 범위는
봇이 아니라 이 스크립트가 정한다. 규칙의 원본은 .agents/pr-review-common.md다.

  collect  PR 정보, 작성자 코멘트, 이전 지적, diff를 --out 디렉터리에 쓴다. GITHUB_OUTPUT에 seen(작성자 코멘트의 최대 ID)과
           version(읽은 요약의 판)을 쓴다.
           이전 회차가 검토한 커밋과 head가 같고 그 뒤 작성자 코멘트가 없으면 skip=true를 쓴다.
           요약에 1단 미확인 커밋이나 1단 대조 실패가 있으면 skip=true를 쓰지 않는다.
  post     환경 변수의 봇 결과(JSON)를 검증해 인라인 코멘트와 요약 1개를 쓴다.
           PR_REVIEW_SEEN(collect가 낸 seen)은 상태에 적고, 이 번호까지의 작성자 코멘트만 소명으로 받는다.
           결과는 PR_REVIEW_RESULT(bug), PR_REVIEW_RESULT_SECURITY, PR_REVIEW_RESULT_CONFIRM에서 읽는다.
           PR_REVIEW_EXPECTED(쉼표로 나눈 bug, security, confirm)에 적힌 결과만 읽고, bug는 적히지 않아도 읽는다.
           security가 적혀 있으면 두 리뷰어의 결과를 지적 목록 하나로 합친다. 하나만 있으면 그 결과를 게시하고 미완료로 끝낸다.
           confirm이 적혀 있으면 확인 결과로 게시할 지적을 정하고 같은 결함을 묶는다.
           확인 결과가 없으면 새 P0·P1을 모두 "확인 안 됨"으로 게시하고, 미완료로 보지 않는다.
           결과 스키마와 맞지 않는 결과는 없는 것으로 본다.
           PR_REVIEW_MODEL, PR_REVIEW_TURNS, PR_REVIEW_MAX_TURNS, PR_REVIEW_SUBTYPE, PR_REVIEW_COST는 요약의 검토 기록에 적는다.
           보안 리뷰와 확인 호출의 측정 값은 PR_REVIEW_SECURITY_MODEL, PR_REVIEW_CONFIRM_MODEL처럼 단계 이름을 넣은 변수에서 읽는다.
           PR_REVIEW_OMITTED(stage가 낸 omitted)의 경로는 요약의 "적용하지 못한 저장소 지시" 절에 적는다.
           PR의 커밋을 1단 결과 코멘트와 대조해 1단 미확인 커밋이나 대조 실패를 요약에 적는다. 판정과 exit code는 바꾸지 않는다.
           봇 결과가 하나도 없으면 미완료 요약을 쓰고 앞 회차의 요약은 그 안에 접는다. 요약이 이미 이 커밋의 판정을 담고 있으면 고치지 않는다.
           PR_REVIEW_VERSION(collect가 낸 version)이 지금 요약의 판과 다르면 쓰지 않는다. 이미 게시한 결과면 요약이 이 커밋의 판정을 보여 줄 때만 exit 0이고,
           다른 결과가 먼저 게시됐으면 게시하지 못한 새 P0·P1을 로그에 적고 exit 1이다.
           결과가 하나라도 있는데 PR_REVIEW_VERSION이나 PR_REVIEW_SEEN이 없거나 꼴이 맞지 않으면 쓰지 않고 exit 1이다. 결과가 없으면 지금 요약의 판을 읽은 것으로 본다.
           실행의 커밋이 PR의 head가 아니면 쓰지 않는다.
  stage    모델 단계 하나의 시스템 프롬프트를 --ref 커밋의 파일로 만들어 --out에 쓴다. --input은 collect가 쓴 디렉터리다.
           그 안의 changed-paths.json에 적힌 경로마다 상위 디렉터리의 REVIEW.md를 시스템 프롬프트의 끝에 붙인다.
           GITHUB_OUTPUT에 omitted(상한을 넘겨 붙이지 않은 REVIEW.md의 경로 목록)와 schema(결과 스키마)를 한 줄 JSON으로 쓴다.
           GITHUB_OUTPUT이 없으면 같은 줄을 표준 출력에 쓴다. 시스템 프롬프트를 만들지 못하면 둘 다 쓰지 않는다.
  candidates
           확인 호출이 볼 새 P0·P1을 --out 디렉터리의 candidates.json에 쓰고 GITHUB_OUTPUT에 candidates(쓴 건수)를 쓴다.
           결과는 post와 같은 환경 변수(PR_REVIEW_RESULT, PR_REVIEW_RESULT_SECURITY, PR_REVIEW_EXPECTED)로 읽는다.
           PR_REVIEW_EXPECTED가 없거나 두 리뷰어의 결과가 모두 없으면 candidates를 쓰지 않고 실패한다.
  usage    모델 단계의 측정 값 model, turns, subtype, cost를 GITHUB_OUTPUT에 쓴다.
           CLAUDE_OUTCOME과 FALLBACK_OUTCOME(두 모델 단계의 outcome)으로 REVIEW_MODEL과 REVIEW_FALLBACK_MODEL 가운데 돈 모델을 고른다.
           나머지는 액션이 RUNNER_TEMP에 남긴 실행 기록에서 읽는다. 기록을 읽지 못하면 빈 값이다.

Usage: python3 scripts/harness/pr_review.py collect --repo O/R --pr N --head SHA --out DIR
       python3 scripts/harness/pr_review.py post --repo O/R --pr N --head SHA
       python3 scripts/harness/pr_review.py stage --name bug --ref SHA --input DIR --out FILE
       python3 scripts/harness/pr_review.py candidates --out DIR
       python3 scripts/harness/pr_review.py usage
exit 0 완료
     1 post: 기대한 리뷰어의 결과가 하나라도 없거나 스키마와 맞지 않는다. 또는 리뷰가 읽은 요약이 바뀌었거나 그 판이나 seen을 받지 못했다
       candidates: PR_REVIEW_EXPECTED가 없거나, 쓸 수 있는 리뷰어의 결과가 없거나, candidates.json을 쓰지 못했다
       stage: 시스템 프롬프트를 만들지 못했다
     2 인자가 틀렸다
"""
from __future__ import annotations

import argparse
import hashlib
import json
import math
import os
import re
import shutil
import subprocess
import sys
from collections import Counter
from collections.abc import Mapping, Set
from dataclasses import dataclass
from itertools import chain, zip_longest
from pathlib import Path

from _utils import HarnessError, git_paths
from check_docs import glob_to_regex

MARKER = "<!-- pr-review-bot -->"
STAGE1_MARKER = "<!-- stage1-review -->"
# 1단 결과 코멘트에서 회차마다 하나인 줄. 형식의 원본은 pr-review 스킬의 "1단 결과 코멘트" 절이다
STAGE1_ROUND = re.compile(r"- round=[0-9]+ end=([0-9a-f]{40}) verdict=(?:통과|수정 필요|차단)")
STATE_OPEN = "<!-- pr-review-state"
BOT_LOGIN = "github-actions[bot]"
GRADES = ("P0", "P1", "P2")
OPEN, RESOLVED, EXPLAINED = "남음", "해결됨", "소명됨"
STATUSES = (RESOLVED, EXPLAINED, OPEN)  # 가벼운 것부터
NO_VERDICT = "판정 없음"
NO_SUMMARY = "none"  # 요약이 없는 PR의 판
VERSION = re.compile(rf"{NO_SUMMARY}|[0-9a-f]{{16}}")
# 인라인 코멘트의 끝에 적는 키. 봇의 글은 <를 문자 참조로 적어 이 줄을 만들지 못한다
INLINE_KEY = re.compile(r"<!-- pr-review-finding ([0-9a-f]{16}-R[0-9]+-[0-9]+) -->\s*\Z")
# 확인 호출이 후보마다 내는 답
KEEP, REJECT, UNFOUNDED = "유지", "기각", "근거 없음"
UNCONFIRMED = "확인 안 됨"  # 답이 없는 후보에 붙이는 표시
COMMENT_LIMIT = 65536  # GitHub 코멘트 본문의 글자 수 상한
INLINE_LIMIT = 10
NEW_LIMIT = 30
TEXT_LIMIT = 1200
# 봇이 필드로 나눠 내는 글의 글자 수 상한
TITLE_LIMIT = 120
WHEN_LIMIT = 300
WHY_LIMIT = 600
PLACES_LIMIT = 500  # 원인 뒤에 적는, 묶인 후보의 위치 목록. 원인과 합쳐 TEXT_LIMIT을 넘지 않는다
ASK_LIMIT = 120
ASK_WHY_LIMIT = 300
UNVERIFIED_LIMIT = 150
UNVERIFIED_ITEMS = 5
NOTE_LIMIT = 400
CONFIRM_NOTE_LIMIT = 300
REJECTED_LIMIT = 20  # 숨은 상태에 남기는 게시하지 않은 P1의 건수
PATH_LIMIT = 300
RULE_LIMIT = 200
KIND_LIMIT = 40
PROTECTED_LIMIT = 2500  # 직접 읽을 파일 가운데 glob 하나에 맞는 파일의 목록
SECURITY = "보안"  # 지침 "결과" 절의 kind 값
PRE_EXISTING_LIMIT = 5
UNREVIEWED_LIMIT = 20
NOT_COMPARED = "대조하지 않았다."  # 1단 대조를 하지 않은 실행의 failed
RESULT_VARIABLES = {
    "bug": "PR_REVIEW_RESULT",
    "security": "PR_REVIEW_RESULT_SECURITY",
    "confirm": "PR_REVIEW_RESULT_CONFIRM",
}
# 봇이 내는 결과의 JSON 스키마. 필드의 뜻은 지침의 "결과" 절에 있다
RESULT_SCHEMA = {
    "type": "object",
    "properties": {
        "findings": {
            "type": "array",
            "items": {
                "type": "object",
                "properties": {
                    "grade": {"type": "string", "enum": list(GRADES)},
                    "path": {"type": "string"},
                    "line": {"type": "integer"},
                    "title": {"type": "string"},
                    "when": {"type": "string"},
                    "why": {"type": "string"},
                    "rule": {"type": "string"},
                    "kind": {"type": "string"},
                },
                "required": ["grade", "path", "line", "title", "when", "why", "rule", "kind"],
            },
        },
        "pre_existing": {
            "type": "array",
            "items": {
                "type": "object",
                "properties": {
                    "path": {"type": "string"},
                    "line": {"type": "integer"},
                    "title": {"type": "string"},
                    "when": {"type": "string"},
                },
                "required": ["path", "line", "title", "when"],
            },
        },
        "previous": {
            "type": "array",
            "items": {
                "type": "object",
                "properties": {
                    "id": {"type": "string"},
                    "status": {"type": "string", "enum": list(STATUSES)},
                    "note": {"type": "string"},
                },
                "required": ["id", "status"],
            },
        },
        "questions": {
            "type": "array",
            "items": {
                "type": "object",
                "properties": {"ask": {"type": "string"}, "why": {"type": "string"}},
                "required": ["ask", "why"],
            },
        },
        "reviewed": {"type": "string"},
        "unverified": {"type": "array", "items": {"type": "string"}},
    },
    "required": ["findings", "pre_existing", "previous", "questions", "reviewed", "unverified"],
}
FINDING_FIELDS = RESULT_SCHEMA["properties"]["findings"]["items"]["required"]
# 확인 호출이 내는 결과의 JSON 스키마. 필드의 뜻은 .agents/pr-review-confirm.md에 있다
CONFIRM_SCHEMA = {
    "type": "object",
    "properties": {
        "decisions": {
            "type": "array",
            "items": {
                "type": "object",
                "properties": {
                    "id": {"type": "string"},
                    "decision": {"type": "string", "enum": [KEEP, REJECT, UNFOUNDED]},
                    "note": {"type": "string"},
                    "same_as": {"type": "string"},
                },
                "required": ["id", "decision", "note", "same_as"],
            },
        },
    },
    "required": ["decisions"],
}
# 비어 있으면 지적이나 질문의 내용을 알 수 없는 필드. 이 규칙은 스키마가 아니라 matches_schema만 본다
NEVER_EMPTY = ("title", "ask")


@dataclass(frozen=True)
class Stage:
    """모델 단계 하나. prompt_files는 시스템 프롬프트를 이루는 파일이고 적힌 순서로 잇는다."""

    schema: dict
    prompt_files: tuple[str, ...]


STAGES = {
    "bug": Stage(RESULT_SCHEMA, (".agents/pr-review-common.md", "REVIEW.md")),
    "security": Stage(RESULT_SCHEMA, (".agents/pr-review-common.md", "REVIEW.md", ".agents/pr-review-security.md")),
    "confirm": Stage(CONFIRM_SCHEMA, (".agents/pr-review-common.md", "REVIEW.md", ".agents/pr-review-confirm.md")),
}
REVIEWERS = ("bug", "security")  # 지적을 내는 단계. 같은 등급의 후보는 이 순서로 번호를 받는다
CHANGED_PATHS = "changed-paths.json"
CANDIDATES = "candidates.json"
EXECUTION_FILE = "claude-execution-output.json"  # 액션이 RUNNER_TEMP에 남기는 실행 기록
# 시스템 프롬프트에 붙이는 하위 REVIEW.md의 합(바이트).
# Claude Code Review가 하위 REVIEW.md에 두는 상한이다(https://code.claude.com/docs/en/code-review-customize).
DIRECTORY_REVIEW_LIMIT = 150_000
UNKNOWN = "?"
# 요약에 적는 단계 이름
STAGE_LABELS = {"bug": "버그 리뷰", "security": "보안 리뷰", "confirm": "확인"}
# 측정 값의 이름, 버그 리뷰의 환경 변수, 받아들이는 형식
USAGE_VARIABLES = (
    ("model", "PR_REVIEW_MODEL", re.compile(r"[A-Za-z0-9][A-Za-z0-9._\-]{0,59}")),
    ("turns", "PR_REVIEW_TURNS", re.compile(r"[0-9]{1,4}")),
    ("max_turns", "PR_REVIEW_MAX_TURNS", re.compile(r"[0-9]{1,4}")),
    ("subtype", "PR_REVIEW_SUBTYPE", re.compile(r"[a-z][a-z_]{0,39}")),
    ("cost", "PR_REVIEW_COST", re.compile(r"[0-9]{1,6}(\.[0-9]{1,20})?")),
)
# 리뷰 기준과 차단 장치의 glob. 문법은 check_docs.glob_to_regex를 따른다
PROTECTED_PATHS = (
    ".github/workflows/pr-review.yml",
    ".github/workflows/pr-risk.yml",
    ".github/workflows/ci.yml",
    "harness.json",
    ".agents/pr-review-common.md",
    ".agents/pr-review-confirm.md",
    ".agents/pr-review-security.md",
    ".agents/pr-risk-rules.json",
    ".agents/code-review-guideline.md",
    ".agents/skills/pr-review/SKILL.md",
    ".claude/agents/pr-guideline-reviewer.md",
    ".claude/agents/pr-defect-reviewer.md",
    ".claude/settings.json",
    "scripts/harness/pr_review.py",
    "scripts/harness/pr_risk.py",
    "scripts/harness/check_docs.py",
    "scripts/harness/_utils.py",
    "scripts/harness/hooks/pre_tool_use.py",
    "scripts/harness/hooks/stop.py",
    "scripts/harness/githooks/**",
    "**/REVIEW.md",
)
PROTECTED_PATTERNS = {glob: glob_to_regex(glob) for glob in PROTECTED_PATHS}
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


def clean(text: object, limit: int = TEXT_LIMIT) -> str:
    # 짝 없는 서로게이트는 UTF-8로 적지 못해 코멘트로 보낼 수 없다. ?로 바꾼다.
    one_line = " ".join(str(text).encode("utf-8", "replace").decode("utf-8").split())
    # 봇이 낸 글이 요약의 숨은 상태 주석이나 HTML로 읽히지 않게 한다
    return redact(one_line)[:limit].replace("<", "&lt;").replace(">", "&gt;")


def plain(text: object, limit: int = TEXT_LIMIT) -> str:
    """봇의 글을 토큰 꼴을 가린 한 줄로 줄인다. 마크다운으로 적을 때는 markdown을 거친다."""
    return redact(" ".join(str(text).encode("utf-8", "replace").decode("utf-8").split()))[:limit]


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
    return shorten(plain(item.get(name) or ""), limit)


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


def written_path(raw: object, diff_paths: Set[str]) -> str:
    """지적에 적어 둘 경로. 요약, 회차 사이의 비교, 봇이 다음 회차에 여는 파일이 이 값이다.

    diff의 경로면 바꾸지 않는다. diff에 없는 경로와 코멘트에 그대로 적을 수 없는 경로(토큰 꼴, UTF-8이 아닌 글자, PATH_LIMIT보다 긴 것)는
    clean이 UTF-8이 아닌 글자를 ?로 바꾸고, 공백을 한 칸으로 줄이고, 토큰 꼴을 가리고, PATH_LIMIT에서 자르고, <와 >를 바꿔 적는다.
    """
    path = str(raw)
    writable = len(path) <= PATH_LIMIT and redact(path) == path and not NOT_UTF8.search(path)
    return path if writable and path in diff_paths else clean(path, PATH_LIMIT)


def location(path: str, line: int = 0) -> str:
    """요약에 적는 지적의 위치. 경로는 quote_name의 표기로 적어 어떤 경로도 한 줄의 코드 표기 하나에 들어간다."""
    return "`" + quote_name(path, NEEDS_QUOTES_IN_SUMMARY) + (f":{line}" if line else "") + "`"


def protecting_glob(path: str) -> str | None:
    """PROTECTED_PATHS에서 path에 맞는 첫 glob. 보호 파일이 아니면 None이다."""
    # glob을 옮긴 정규식의 `.`은 줄바꿈에 맞지 않는다. 줄바꿈이 든 디렉터리의 파일도 맞도록 빈칸으로 바꿔 댄다.
    name = " ".join(path.splitlines())
    return next((glob for glob, pattern in PROTECTED_PATTERNS.items() if pattern.match(name)), None)


def parse_paths(text: str) -> list[str]:
    """경로 목록을 적은 JSON을 읽는다. 문자열 목록이 아니면 ValueError다."""
    paths = json.loads(text)
    if not isinstance(paths, list) or not all(isinstance(path, str) for path in paths):
        raise ValueError(f"경로 목록이 문자열 목록이 아니다: {text[:200]!r}")
    return paths


def read_omitted(env: Mapping[str, str]) -> list[str] | None:
    """stage가 시스템 프롬프트에 붙이지 않은 하위 REVIEW.md의 경로. 읽지 못하면 None이다."""
    raw = env.get("PR_REVIEW_OMITTED", "")
    try:
        return parse_paths(raw) if raw else []
    except ValueError:
        return None


def parse_state(body: str) -> dict | None:
    start = body.rfind(STATE_OPEN)
    if start < 0:
        return None
    end = body.find("-->", start)
    if end < 0:
        return None
    try:
        state = json.loads(body[start + len(STATE_OPEN):end])
    except json.JSONDecodeError:
        return None
    # seen, pre_existing, verdict, stage1, counts, rejected, version 가운데 하나라도 없는 주석은 상태로 읽지 않는다. 그 PR은 1회차부터 다시 시작한다.
    if not isinstance(state, dict) or type(state.get("seen")) is not int:
        return None
    if not isinstance(state.get("pre_existing"), list) or not isinstance(state.get("verdict"), str):
        return None
    if not isinstance(state.get("counts"), dict) or not isinstance(state.get("rejected"), list):
        return None
    if not VERSION.fullmatch(str(state.get("version"))):
        return None
    stage1 = state.get("stage1")
    if not isinstance(stage1, dict) or not isinstance(stage1.get("unreviewed"), list) or not isinstance(stage1.get("failed"), str):
        return None
    # 해결되지 않은 지적은 요약과 previous.json에 글을 다시 적고, by의 리뷰어에게서 답을 받고, open_at으로 해결됨을 받을지 정한다.
    # 필드가 하나라도 없으면 1회차부터 다시 센다.
    left = [f for f in state.get("findings", []) if f.get("status") != RESOLVED]
    if not all(name in f for f in left for name in ("title", "when", "why", "by", "open_at")):
        return None
    return state


def digest(text: str) -> str:
    return hashlib.sha256(text.encode("utf-8", "replace")).hexdigest()[:16]


def summary_version(body: str | None) -> str:
    """요약의 판. 상태를 읽지 못하는 요약은 본문이 판을 정한다."""
    if body is None:
        return NO_SUMMARY
    state = parse_state(body)
    return state["version"] if state else digest(body)


def find_previous_summary(comments: list[dict]) -> dict | None:
    """검토 봇 계정이 쓴 마지막 요약. 다른 계정이 marker를 흉내 낸 코멘트는 무시한다."""
    for comment in reversed(comments):
        login = (comment.get("user") or {}).get("login")
        if login == BOT_LOGIN and (comment.get("body") or "").startswith(MARKER):
            return comment
    return None


def shows_verdict(state: dict | None, head: str) -> bool:
    """요약이 이 커밋의 판정을 보여 주는가. 미완료 표시가 있으면 상태의 커밋이 같아도 아니다."""
    return bool(state) and state.get("sha") == head and not state.get("incomplete")


def has_stage1_gap(stage1: dict) -> bool:
    """1단 미확인 커밋이 있거나 대조하지 못했는가."""
    return bool(stage1["unreviewed"] or stage1["failed"])


def next_round(state: dict | None) -> int:
    return int(state["round"]) + 1 if state else 1


def read_usage(env: Mapping[str, str], stage_name: str = "bug") -> dict:
    """단계 하나의 측정 값. 없거나 형식이 맞지 않는 값은 UNKNOWN이다."""
    prefix = "PR_REVIEW_" if stage_name == "bug" else f"PR_REVIEW_{stage_name.upper()}_"
    usage = {}
    for name, variable, pattern in USAGE_VARIABLES:
        value = env.get(prefix + variable.removeprefix("PR_REVIEW_"), "")
        usage[name] = value if pattern.fullmatch(value) else UNKNOWN
    return usage


def usage_line(stage_name: str, usage: dict) -> str:
    return (
        f"- {STAGE_LABELS[stage_name]}: 모델 {usage['model']} · 턴 {usage['turns']}/{usage['max_turns']}"
        f" · 종료 {usage['subtype']} · 비용 ${usage['cost']}"
    )


def matches_schema(value: object, schema: dict, name: str = "") -> bool:
    """값이 스키마의 자료형, 필수 필드, enum과 맞고 NEVER_EMPTY의 글이 비어 있지 않은가. 스키마에 없는 필드는 보지 않는다."""
    kind = schema["type"]
    if kind == "object":
        return (
            isinstance(value, dict)
            and all(key in value for key in schema["required"])
            and all(matches_schema(value[key], sub, key) for key, sub in schema["properties"].items() if key in value)
        )
    if kind == "array":
        return isinstance(value, list) and all(matches_schema(item, schema["items"]) for item in value)
    if kind == "integer":
        # bool은 int의 하위 클래스라 isinstance로는 걸러지지 않는다
        return type(value) is int
    return isinstance(value, str) and value in schema.get("enum", [value]) and (name not in NEVER_EMPTY or bool(value.strip()))


def expected_stages(env: Mapping[str, str]) -> set[str]:
    """결과를 기대하는 단계. bug는 늘 기대한다."""
    return {"bug"} | {name.strip() for name in env.get("PR_REVIEW_EXPECTED", "").split(",") if name.strip()}


def raw_result(env: Mapping[str, str], name: str) -> str:
    return env.get(RESULT_VARIABLES.get(name, ""), "")


def result_version(read: str, head: str, env: Mapping[str, str]) -> str:
    """이 결과로 만들 요약의 판. 읽은 판, 커밋, 결과가 그대로면 post를 다시 돌려도 값이 바뀌지 않는다."""
    return digest(json.dumps([read, head, [[name, raw_result(env, name)] for name in sorted(expected_stages(env))]]))


def read_results(env: Mapping[str, str]) -> dict[str, dict] | None:
    """기대한 단계의 결과 가운데 쓸 수 있는 것. 리뷰어의 결과가 하나도 없거나 모르는 단계를 기대하면 None이다.

    없거나 단계의 스키마와 맞지 않는 리뷰어의 결과는 빠진다.
    기대한 확인 결과를 쓸 수 없으면 답이 하나도 없는 결과로 읽는다. confirm이 없는 것은 기대하지 않은 실행뿐이다.
    """
    names = expected_stages(env)
    if names - STAGES.keys():
        return None
    results = {}
    for name in STAGES:
        if name not in names:
            continue
        try:
            value = json.loads(raw_result(env, name))
        except ValueError:
            value = None
        if matches_schema(value, STAGES[name].schema):
            results[name] = value
        elif name == "confirm":
            results[name] = {"decisions": []}
    return results if any(name in results for name in REVIEWERS) else None


def new_candidates(results: Mapping[str, dict]) -> tuple[list[dict], Counter]:
    """리뷰어들이 낸 새 P0·P1에 C1부터 번호를 매긴 것과 리뷰어마다의 전체 건수. P0이 앞이고 합쳐서 NEW_LIMIT에서 자른다.

    candidates와 post가 함께 쓴다. 확인 호출은 번호로만 답하므로 두 명령의 번호가 같아야 한다.
    """
    serious = [
        {**f, "by": [name]}
        for name in REVIEWERS if name in results
        for f in results[name].get("findings") or [] if isinstance(f, dict) and f.get("grade") in ("P0", "P1")
    ]
    serious.sort(key=lambda f: GRADES.index(f["grade"]))
    return [{**f, "id": f"C{number}"} for number, f in enumerate(serious[:NEW_LIMIT], 1)], Counter(f["by"][0] for f in serious)


def read_decisions(confirm: dict) -> dict[str, dict]:
    """후보 번호마다 확인 호출의 답. 같은 번호에 답이 둘이거나 까닭이 비어 있으면 뺀다."""
    answers = confirm["decisions"]
    times = Counter(answer["id"] for answer in answers)
    return {answer["id"]: answer for answer in answers if times[answer["id"]] == 1 and plain(answer["note"])}


def confirmed_as(grade: str, answer: dict | None) -> tuple[str, str] | None:
    """게시하는 후보에 붙일 표시와 확인 의견. 게시하지 않으면 None이다. answer가 None이면 답이 없는 것이다."""
    if answer is None:
        return UNCONFIRMED, ""
    if answer["decision"] == KEEP:
        return "", ""
    # P0은 어떤 답을 받아도 게시한다
    if grade != "P0":
        return None
    return (UNFOUNDED, "") if answer["decision"] == UNFOUNDED else ("", field_text(answer, "note", CONFIRM_NOTE_LIMIT))


def group_candidates(listed: list[dict], decisions: dict[str, dict]) -> list[list[dict]]:
    """확인 호출이 같은 결함이라고 답한 후보끼리 묶는다. 앞 번호를 가리키는 P1의 same_as만 받는다.

    P0은 다른 후보에 묶지 않는다. 확인이 서로 다른 P0을 같은 결함으로 답해도 P0마다 지적이 남는다.
    """
    groups: list[list[dict]] = []
    group_of: dict[str, list[dict]] = {}
    for item in listed:
        # 이 시점의 group_of에는 앞 번호만 있다. 자기 번호, 뒤 번호, 모르는 번호는 찾지 못한다
        same_as = "" if item["grade"] == "P0" else decisions.get(item["id"], {}).get("same_as", "")
        group = group_of.get(same_as)
        if group is None:
            group = []
            groups.append(group)
        group.append(item)
        group_of[item["id"]] = group
    return groups


def with_places(why: str, places: list[str]) -> str:
    """원인 뒤에 묶인 후보의 위치를 적는다. PLACES_LIMIT을 넘는 위치는 건수만 적는다."""
    if not places:
        return why
    kept, size = [], 0
    for place in places:
        size += len(place)
        if size > PLACES_LIMIT:
            break
        kept.append(place)
    rest = len(places) - len(kept)
    listed = ", ".join([*kept, *([f"{rest}곳은 검토 기록에 적었다"] if rest else [])])
    return f"{why} · 묶인 후보의 위치: {listed}".removeprefix(" · ")


def read_answers(found: dict) -> dict[str, dict]:
    """한 리뷰어가 이전 지적에 낸 답. 같은 번호에 답이 여럿이면 남음, 소명됨, 해결됨의 순서로 앞의 것을 쓴다."""
    heaviest_last = sorted(found.get("previous") or [], key=lambda answer: STATUSES.index(answer["status"]))
    return {answer["id"]: answer for answer in heaviest_last}


def accepts(finding: dict, status: object, head: str, explanations: str) -> bool:
    """이전 지적에 봇이 답한 상태를 받는가. 받지 않은 답은 빠진 답과 똑같이 앞 상태로 본다."""
    if status == RESOLVED:
        # 남음이라고 답한 커밋에서 코드가 바뀌지 않았으면 해결될 수 없다
        return finding["open_at"] != head
    if status == EXPLAINED and finding["status"] != EXPLAINED:
        # \b는 한글을 낱말 글자로 보아 "R1-1은"에서 번호를 찾지 못한다
        return bool(re.search(rf"(?<![A-Za-z0-9-]){re.escape(finding['id'])}(?![0-9])", explanations))
    return status in STATUSES


def update_previous(finding: dict, answers: Mapping[str, Mapping[str, dict]], head: str, explanations: str) -> None:
    """이전 지적의 상태와 글을 그 지적을 낸 리뷰어들의 답으로 고친다. answers는 결과를 낸 리뷰어마다 지적 번호별 답이다."""
    if finding["status"] == RESOLVED or not all(name in answers for name in finding["by"]):
        return
    given = []
    for name in finding["by"]:
        update = answers[name].get(finding["id"], {})
        if not accepts(finding, update.get("status"), head, explanations):
            continue
        status, note = update["status"], plain(update.get("note", ""), NOTE_LIMIT)
        if finding["grade"] == "P0" and status == EXPLAINED:
            status, note = OPEN, "P0은 소명으로 내려가지 않는다"
        given.append((status, note))
    if not given:
        return
    # 빠진 답을 채우기 전에 본다. 앞 상태가 남음인 것은 이 커밋에서 남음이라고 답한 것이 아니다
    if any(status == OPEN for status, _ in given):
        finding["open_at"] = head
    if len(given) < len(finding["by"]):
        # 위치만 남긴 상태(only_place)의 지적에는 note가 없다
        given.append((finding["status"], finding.get("note", "")))
    statuses = {status for status, _ in given}
    finding["status"] = OPEN if OPEN in statuses else RESOLVED if statuses == {RESOLVED} else EXPLAINED
    finding["note"] = next((note for status, note in given if status == finding["status"] and note), "")


def select_pre_existing(items: object, state: dict | None, since_paths: Set[str], pr_paths: Set[str]) -> tuple[list[dict], int]:
    """요약에 새로 적을 원래 있던 결함과 적지 못한 건수.

    앞 회차에 적은 위치(경로와 줄)는 다시 적지 않는다. 이전 회차 뒤에 바뀐 파일(since_paths)이 있으면 그 파일의 것만 적는다.
    since_paths가 비어 있으면 봇이 diff-since-last.patch 없이 전체를 보았으므로 모두 받는다.
    상한은 앞 회차 것을 합쳐 센다.
    """
    listed = (state or {}).get("pre_existing", [])
    known = {(f["path"], f["line"]) for f in listed}
    kept = []
    for item in items if isinstance(items, list) else []:
        if not isinstance(item, dict):
            continue
        raw_path, line = str(item.get("path", "")), item.get("line")
        path = written_path(raw_path, pr_paths)
        if not path or type(line) is not int or line <= 0 or (path, line) in known:
            continue
        if since_paths and raw_path not in since_paths:
            continue
        known.add((path, line))
        kept.append({
            "path": path,
            "line": line,
            "title": field_text(item, "title", TITLE_LIMIT),
            "when": field_text(item, "when", WHEN_LIMIT),
        })
    room = max(PRE_EXISTING_LIMIT - len(listed), 0)
    return kept[:room], len(kept[room:])


def open_counts(findings: list[dict]) -> tuple[int, int]:
    """남은 P0과 P1의 건수."""
    still_open = [f["grade"] for f in findings if f["status"] == OPEN]
    return still_open.count("P0"), still_open.count("P1")


def resolved_count(findings: list[dict]) -> int:
    return sum(f["status"] == RESOLVED for f in findings)


def stage1_result(commits: int = 0, unreviewed: list[str] | None = None, failed: str = "") -> dict:
    """1단 대조의 결과. commits는 대조한 커밋 수, unreviewed는 1단 미확인 커밋(7자), failed는 대조하지 못한 까닭이다."""
    return {"commits": commits, "unreviewed": unreviewed or [], "failed": failed}


def build_review(
    bug: dict | None,
    state: dict | None,
    head: str,
    pr_paths: set[str],
    seen: int = 0,
    since_paths: set[str] = frozenset(),
    usage: dict | None = None,
    omitted: list[str] | None = (),
    stage1: dict | None = None,
    confirm: dict | None = None,
    security: dict | None = None,
    incomplete: str = "",
    version: str = NO_SUMMARY,
    explanations: str = "",
) -> dict:
    """리뷰어들의 결과와 이전 상태로 이번 회차의 지적 목록, 판정, 게시 대상을 정한다.

    bug와 security는 두 리뷰어의 결과이고, 결과가 없는 리뷰어는 None이다.
    seen은 봇이 읽은 작성자 코멘트의 최대 ID, since_paths는 이전 회차 뒤에 바뀐 파일, usage는 단계마다의 측정 값이다.
    omitted는 봇이 받지 못한 하위 REVIEW.md의 경로이고, 그 목록을 읽지 못했으면 None이다.
    stage1은 compare_stage1의 결과다. 주지 않으면 대조하지 않은 것으로 적는다.
    confirm은 확인 결과다. 확인을 기대하지 않은 실행은 None이고 새 P0·P1을 모두 게시한다.
    incomplete는 기대한 리뷰어 하나가 결과를 내지 못한 까닭이다. 있으면 판정을 내지 않고 검토 커밋과 seen은 앞 회차의 것으로 둔다.
    version은 이 결과로 만들 요약의 판, explanations는 seen까지의 작성자 코멘트를 이은 글이다.
    """
    results = {name: found for name, found in zip(REVIEWERS, (bug, security)) if found is not None}
    round_no = next_round(state)
    previous = [dict(f) for f in (state or {}).get("findings", [])]
    answers = {name: read_answers(found) for name, found in results.items()}
    for finding in previous:
        update_previous(finding, answers, head, explanations)

    def place_and_title(item: dict) -> dict:
        return {
            "path": written_path(item.get("path", ""), pr_paths),
            "line": item.get("line") if type(item.get("line")) is int else 0,
            "title": field_text(item, "title", TITLE_LIMIT),
        }

    new, rejected, merged = [], [], []
    listed, candidate_counts = new_candidates(results)
    dropped = candidate_counts.total() - len(listed)
    decisions = read_decisions(confirm) if confirm else {}
    for group in group_candidates(listed, decisions):
        marks = {
            item["id"]: ("", "") if confirm is None else confirmed_as(item["grade"], decisions.get(item["id"])) for item in group
        }
        published = [item for item in group if marks[item["id"]] is not None]
        if not published:
            rejected += [
                {"round": round_no, **place_and_title(item), "note": field_text(decisions[item["id"]], "note", CONFIRM_NOTE_LIMIT), "by": item["by"]}
                for item in group
            ]
            continue
        # 조건이 같으면 min은 앞 번호를 고른다
        item = min(published, key=lambda c: (GRADES.index(c["grade"]), decisions.get(c["id"], {}).get("decision") != KEEP))
        number = f"R{round_no}-{len(new) + 1}"
        others = [{"into": number, "grade": other["grade"], **place_and_title(other)} for other in group if other is not item]
        merged += others
        path = str(item.get("path", ""))
        where = place_and_title(item)
        new.append({
            "id": number,
            "grade": item["grade"],
            **where,
            # 인라인 코멘트의 위치로 보낼 경로. path는 다듬은 글일 수 있어 실제 경로와 다를 수 있다.
            "diff_path": path,
            "when": field_text(item, "when", WHEN_LIMIT),
            "why": with_places(field_text(item, "why", WHY_LIMIT), [location(other["path"], other["line"]) for other in others]),
            "rule": plain(item.get("rule") or "", RULE_LIMIT),
            "kind": plain(item.get("kind") or "", KIND_LIMIT),
            "by": [name for name in REVIEWERS if any(name in member["by"] for member in group)],
            "status": OPEN,
            # 봇이 마지막으로 남음이라고 답한 실행의 head
            "open_at": head,
            "note": "",
            "confirm_mark": marks[item["id"]][0],
            "confirm_note": marks[item["id"]][1],
            # 인라인 코멘트의 주소. post가 단 뒤에 채운다.
            "url": "",
            "inline": path in pr_paths and where["line"] > 0,
        })
    for index, finding in enumerate([f for f in new if f["inline"]]):
        finding["inline"] = index < INLINE_LIMIT

    usage = usage or {"bug": read_usage({})}
    if confirm is None or not listed:
        # 확인 모델이 돌지 않은 실행이다
        usage = {name: values for name, values in usage.items() if name != "confirm"}
    p0, p1 = open_counts(previous + new)
    # NEW_LIMIT을 넘은 후보는 아무도 확인하지 않았다. 앞의 후보가 모두 기각되어도 통과로 보지 않는다
    verdict = NO_VERDICT if incomplete else "차단" if p0 else "수정 필요" if p1 or dropped else "통과"
    unverified = [
        [text for item in (found.get("unverified") or []) if (text := shorten(plain(item), UNVERIFIED_LIMIT))]
        for found in results.values()
    ]
    # 상한에서 한 리뷰어의 질문이 다른 리뷰어의 것을 모두 밀어내지 않게 번갈아 놓는다
    questions = [q for pair in zip_longest(*(found.get("questions") or [] for found in results.values())) for q in pair if q]
    old_defects = [found.get("pre_existing") for found in results.values()]
    pre_existing, pre_existing_dropped = select_pre_existing(
        list(chain.from_iterable(items for items in old_defects if isinstance(items, list))), state, since_paths, pr_paths,
    )
    return {
        "round": round_no,
        "version": version,
        "head": head,
        "sha": (state or {}).get("sha", "") if incomplete else head,
        "seen": (state or {}).get("seen", 0) if incomplete else seen,
        "verdict": verdict,
        "incomplete": incomplete,
        "p0": p0,
        "p1": p1,
        "p2": sum(isinstance(f, dict) and f.get("grade") == "P2" for found in results.values() for f in found.get("findings") or []),
        "dropped": dropped,
        "previous": previous,
        "resolved": resolved_count(previous) - resolved_count((state or {}).get("findings", [])),
        "new": new,
        "counts": {
            name: {
                "candidates": candidate_counts[name],
                "rejected": sum(name in item["by"] for item in rejected),
                "published": sum(name in finding["by"] for finding in new),
            }
            for name in results
        },
        "rejected": rejected,
        "rejected_listed": (state or {}).get("rejected", []),
        "merged": merged,
        "pre_existing": pre_existing,
        "pre_existing_dropped": pre_existing_dropped,
        "pre_existing_listed": [dict(f) for f in (state or {}).get("pre_existing", [])],
        "usage": usage,
        "questions": [
            {"ask": field_text(q, "ask", ASK_LIMIT), "why": field_text(q, "why", ASK_WHY_LIMIT)} for q in questions[:NEW_LIMIT]
        ],
        "protected": sorted(path for path in pr_paths if protecting_glob(path)),
        "omitted": omitted,
        "stage1": stage1 or stage1_result(failed=NOT_COMPARED),
        "reviewed": {name: text for name, found in results.items() if (text := plain(found.get("reviewed", "")))},
        "unverified": [text for texts in unverified for text in texts[:UNVERIFIED_ITEMS]],
        "unverified_dropped": sum(len(texts[UNVERIFIED_ITEMS:]) for texts in unverified),
    }


EMPTIED = " 숨은 상태에서 게시하지 않은 P1의 목록을 비웠다."


@dataclass(frozen=True)
class Cut:
    """요약을 COMMENT_LIMIT 안에 넣으려고 줄이는 정도."""

    record: bool = False  # 검토 기록에서 해결된 지적의 목록, 게시하지 않은 P1의 목록, 묶인 후보의 제목, 읽은 것을 뺀다
    without: tuple[str, ...] = ()  # 보이는 글에서 뺄 필드
    shown: int = TEXT_LIMIT  # 보이는 글 하나의 글자 수
    kept: int = TEXT_LIMIT  # 숨은 상태에 남기는 글 하나의 글자 수
    places: bool = False  # 해결되지 않은 지적을 only_place로 줄이고 숨은 상태의 rejected를 비운다

    def bullets(self, item: dict, labels: Mapping[str, str]) -> list[str]:
        """labels에 적힌 필드의 글을 순서대로 불렛으로 적는다. 비어 있거나 뺀 글은 적지 않는다."""
        return [
            f"- {label}{markdown(shorten(item[name], self.shown))}"
            for name, label in labels.items() if item.get(name) and name not in self.without
        ]

    def notice(self, rejected: list[dict]) -> list[str]:
        """줄인 사실. rejected는 줄이기 전의 숨은 상태에 있던 게시하지 않은 P1이다."""
        parts = ["검토 기록"] if self.record else []
        parts += ["보이는 글"] if self.without or self.shown < TEXT_LIMIT else []
        parts += ["숨은 상태의 글"] if self.kept < TEXT_LIMIT or self.places else []
        if not parts:
            return []
        left = " 지적은 번호, 등급, 위치, 상태만 남겼다." if self.places else ""
        left += EMPTIED if self.places and rejected else ""
        return ["", f"요약이 GitHub 코멘트 상한({COMMENT_LIMIT:,}자)을 넘어 {', '.join(parts)}을 줄였다.{left}"]


NO_CAUSE, TITLE_ONLY = ("why",), ("why", "when")
# 앞에서부터 해 보고 상한에 드는 첫 번째를 쓴다. 숨은 상태의 글은 다음 회차의 봇이 읽으므로 마지막에 줄인다.
CUTS = (
    Cut(),
    Cut(True),
    Cut(True, NO_CAUSE),
    Cut(True, TITLE_ONLY),
    Cut(True, TITLE_ONLY, 100),
    Cut(True, TITLE_ONLY, 30),
    Cut(True, TITLE_ONLY, 30, 300),
    Cut(True, TITLE_ONLY, 30, 100),
    Cut(True, TITLE_ONLY, 30, 30),
    Cut(True, TITLE_ONLY, 30, 30, True),
)


def only_place(finding: dict) -> dict:
    """번호, 등급, 위치, 낸 리뷰어, 상태와 open_at만 남긴 지적. 글의 필드가 없으면 parse_state가 상태로 읽지 않아 빈 글로 둔다."""
    return {**{key: finding[key] for key in ("id", "grade", "path", "line", "by", "status", "open_at")}, "title": "", "when": "", "why": ""}


def section(title: str, lines: list[str]) -> list[str]:
    """내용이 있을 때만 쓰는 절."""
    return ["", f"#### {title}", *lines] if lines else []


def folded(title: str, text: str) -> list[str]:
    # 빈 줄이 없으면 GitHub이 안쪽 글을 마크다운으로 읽지 않는다
    return ["", "<details>", f"<summary>{title}</summary>", "", text, "", "</details>"]


def finding_head(finding: dict) -> str:
    return f"- [{finding['grade']}] {finding['id']} {location(finding['path'], finding['line'])}"


def nested(bullets: list[str]) -> list[str]:
    return [f"  {line}" for line in bullets]


FINDING_LABELS = {"title": "", "when": "조건: ", "why": "원인: ", "rule": "규칙: ", "confirm_note": "확인 의견: "}


def finding_lines(finding: dict, cut: Cut) -> list[str]:
    """지적 하나. 첫 줄은 등급, 번호, 위치이고 글은 하위 불렛이다. 원인은 인라인 코멘트에 있으면 적지 않는다."""
    head = [finding_head(finding)]
    head += [SECURITY] if finding.get("kind") == SECURITY else []
    head += [finding["confirm_mark"]] if finding.get("confirm_mark") else []
    # only_place로 줄인 지적은 인라인이 있었는지 알 수 없다
    if "url" in finding:
        head.append(f"[인라인]({finding['url']})" if finding["url"] else "인라인 없음")
    labels = {name: label for name, label in FINDING_LABELS.items() if name != "why" or not finding.get("url")}
    if finding["status"] == EXPLAINED:
        labels["note"] = "소명: "
    return [" · ".join(head), *nested(cut.bullets(finding, labels))]


def inline_body(finding: dict, key: str) -> str:
    """인라인 코멘트의 글. 첫 줄은 등급, 번호, 제목이고 끝 줄은 post를 다시 돌릴 때 견주는 키다."""
    below = Cut().bullets(finding, {"confirm_mark": "", **{name: label for name, label in FINDING_LABELS.items() if name != "title"}})
    return "\n".join([f"[{finding['grade']}] {finding['id']} {markdown(finding['title'])}", *([""] if below else []), *below, "", f"<!-- pr-review-finding {key} -->"])


def open_lines(previous: list[dict], new: list[dict], cut: Cut) -> list[str]:
    """남은 지적. P0이 먼저이고, 같은 등급에서는 앞 회차부터 남은 것이 먼저다."""
    left = [f for f in previous if f["status"] == OPEN] + new
    left.sort(key=lambda f: GRADES.index(f["grade"]))
    return [line for finding in left for line in finding_lines(finding, cut)]


def stage1_lines(stage1: dict) -> list[str]:
    if stage1["failed"]:
        return [f"1단 결과 코멘트와 대조하지 못했다. {stage1['failed']}"]
    unreviewed = stage1["unreviewed"]
    if not unreviewed:
        return []
    lines = ["1단 결과 코멘트의 검토 끝 커밋이 덮지 않는 커밋이다. 1단을 거친 뒤 병합한다."]
    lines += [f"- {sha}" for sha in unreviewed[:UNREVIEWED_LIMIT]]
    if len(unreviewed) > UNREVIEWED_LIMIT:
        lines.append(f"- {UNREVIEWED_LIMIT}개를 넘어 {len(unreviewed) - UNREVIEWED_LIMIT}개는 적지 않았다.")
    return lines


def question_lines(questions: list[dict], cut: Cut) -> list[str]:
    return [line for q in questions for line in (*cut.bullets(q, {"ask": ""}), *nested(cut.bullets(q, {"why": "까닭: "})))]


def unverified_lines(review: dict, cut: Cut) -> list[str]:
    lines = [f"- {markdown(shorten(text, cut.shown))}" for text in review["unverified"]]
    if review["unverified_dropped"]:
        each = "리뷰어마다 " if len(review["counts"]) > 1 else ""
        lines.append(f"- {each}{UNVERIFIED_ITEMS}개를 넘어 {review['unverified_dropped']}개는 적지 않았다.")
    return lines


def protected_lines(paths: list[str]) -> list[str]:
    """바뀐 보호 파일. glob에 맞는 경로는 PR이 정해 길이와 개수에 끝이 없으므로, 목록이 길면 glob마다 건수만 적는다.

    일부만 골라 적지 않는다. PR이 더한 파일이 다른 보호 파일을 목록에서 밀어낼 수 있다.
    """
    if not paths:
        return []
    by_glob: dict[str, list[str]] = {}
    for path in paths:
        by_glob.setdefault(protecting_glob(path), []).append(f"- {location(path)}")
    lines = sorted(line for glob, listed in by_glob.items() if "*" not in glob for line in listed)
    for glob in PROTECTED_PATHS:
        listed = by_glob.get(glob, []) if "*" in glob else []
        if sum(map(len, listed)) > PROTECTED_LIMIT:
            listed = [f"- `{glob}`에 맞는 파일 {len(listed)}개. 목록이 길어 적지 않았다. PR의 파일 목록에서 확인한다."]
        lines += listed
    return ["이 PR이 리뷰 기준이나 차단 장치를 바꾼다. 봇의 판정과 무관하게 병합 전에 직접 읽는다.", *lines]


def omitted_lines(omitted: list[str] | None) -> list[str]:
    if omitted is None:
        return ["하위 `REVIEW.md` 가운데 봇에게 넘기지 못한 것의 목록을 읽지 못했다."]
    if not omitted:
        return []
    return [
        f"하위 `REVIEW.md`의 합이 {DIRECTORY_REVIEW_LIMIT:,}바이트를 넘어 아래 파일은 봇에게 넘기지 않았다.",
        *(f"- {location(path)}" for path in omitted),
    ]


def pre_existing_lines(review: dict, cut: Cut) -> list[str]:
    lines = []
    for defect in review["pre_existing"]:
        lines += [f"- {location(defect['path'], defect['line'])}", *nested(cut.bullets(defect, {"title": "", "when": "조건: "}))]
    if review["pre_existing_listed"]:
        listed = ", ".join(location(f["path"], f["line"]) for f in review["pre_existing_listed"])
        lines.append(f"- 앞 회차에 적은 위치(줄 번호는 적은 회차의 커밋 기준): {listed}")
    if review["pre_existing_dropped"]:
        lines.append(f"- PR당 {PRE_EXISTING_LIMIT}건을 넘어 {review['pre_existing_dropped']}건은 적지 않았다.")
    return lines


def rejected_lines(item: dict, cut: Cut) -> list[str]:
    """확인 단계가 게시에서 뺀 P1 하나."""
    return [f"- [P1] {location(item['path'], item['line'])}", *nested(cut.bullets(item, {"title": "", "note": "까닭: "}))]


def merged_lines(items: list[dict], cut: Cut) -> list[str]:
    """다른 후보와 같은 결함이라 따로 게시하지 않은 후보. 잘못 묶인 결함을 사람이 볼 수 있게 위치는 줄이지 않는다."""
    if not items:
        return []
    lines = [f"- 같은 결함으로 묶은 후보 {len(items)}건"]
    for item in items:
        lines.append(f"  - [{item['grade']}] {location(item['path'], item['line'])} · {item['into']}에 묶음")
        lines += [] if cut.record else nested(nested(cut.bullets(item, {"title": ""})))
    return lines


def record_lines(review: dict, cut: Cut) -> list[str]:
    """병합하는 사용자가 정할 것이 없는 기록."""
    resolved = [f for f in review["previous"] if f["status"] == RESOLVED]
    lines = [f"- 해결된 지적 {len(resolved)}건"] if resolved else []
    if not cut.record:
        lines += [f"  {finding_head(f)}" for f in resolved]
    for name, counts in review["counts"].items():
        lines.append(f"- {STAGE_LABELS[name]}: 후보 {counts['candidates']} · 기각 {counts['rejected']} · 게시 {counts['published']}")
        if not cut.record:
            lines += nested([line for item in review["rejected"] if name in item["by"] for line in rejected_lines(item, cut)])
    lines += merged_lines(review["merged"], cut)
    if review["p2"]:
        lines.append(f"- 게시하지 않은 P2 {review['p2']}건")
    if not cut.record:
        for name, text in review["reviewed"].items():
            reader = f"{STAGE_LABELS[name]}가 " if len(review["counts"]) > 1 else ""
            lines.append(f"- {reader}읽은 것: {markdown(text)}")
    if not has_stage1_gap(review["stage1"]):
        lines.append(f"- 1단 결과 코멘트와 대조한 커밋 {review['stage1']['commits']}개")
    return [*lines, *(usage_line(name, values) for name, values in review["usage"].items())]


def hidden_state(state: dict) -> str:
    # 지적 120건이면 구분자의 빈칸만 수천 자다. 상한에서 줄일 글을 늘리지 않게 뺀다
    encoded = json.dumps(state, ensure_ascii=False, separators=(",", ":")).replace("<", "\\u003c").replace(">", "\\u003e")
    return f"{STATE_OPEN} {encoded} -->"


def kept_finding(finding: dict, cut: Cut) -> dict:
    """숨은 상태에 남길 지적. 해결된 지적은 다음 회차의 봇이 읽지 않으므로 글을 남기지 않는다."""
    if finding["status"] == RESOLVED:
        return {key: finding[key] for key in ("id", "grade", "path", "line", "status")}
    if cut.places:
        return only_place(finding)
    texts = {key: shorten(finding[key], cut.kept) for key in ("title", "when", "why", "rule", "note", "confirm_note") if key in finding}
    kept = ("id", "grade", "path", "line", "kind", "by", "status", "open_at", "confirm_mark", "url")
    return {**{key: finding[key] for key in kept if key in finding}, **texts}


def kept_rejected(rejected: list[dict], cut: Cut) -> list[dict]:
    """숨은 상태에 남길 게시하지 않은 P1."""
    if cut.places:
        return []
    return [
        {**{key: item[key] for key in ("round", "path", "line")}, **{key: shorten(item[key], cut.kept) for key in ("title", "note")}}
        for item in rejected
    ]


INCOMPLETE_HEAD = "### 봇 판정: 없음(미완료)"


def unfinished_line(head: str, reason: str) -> str:
    return f"커밋 {head[:7]}의 검토를 마치지 못했다. {reason}"


def no_result_reason(who: str, info: dict, usage: dict) -> str:
    """who가 결과를 내지 못한 까닭. usage는 그 단계의 측정 값이다."""
    changed = int(info.get("additions") or 0) + int(info.get("deletions") or 0)
    cause = f"턴 상한({usage['max_turns']})에 닿아 " if usage["subtype"] == "error_max_turns" else ""
    return f"{who} {cause}결과를 내지 못했다(바뀐 파일 {int(info.get('changed_files') or 0)}개, {changed}줄)."


def dropped_line(count: int) -> str:
    return f"- 새 지적이 {NEW_LIMIT}건을 넘어 {count}건은 적지 않았다."


def round_line(review: dict) -> str:
    if review["incomplete"]:
        return f"{review['round']}회차 · {unfinished_line(review['head'], review['incomplete'])}"
    line = f"{review['round']}회차 · 검토 커밋 {review['head'][:7]}"
    if review["round"] == 1:
        return line
    left = sum(open_counts(review["previous"]))
    return f"{line} · 해결 {review['resolved']} · 남음 {left} · 새 지적 {len(review['new'])}"


def summary_text(review: dict, cut: Cut) -> str:
    findings = [kept_finding(f, cut) for f in review["previous"] + review["new"]]
    previous, new = review["previous"], review["new"]
    if cut.places:
        previous, new = findings[:len(previous)], findings[len(previous):]
    explained = [f for f in previous if f["status"] == EXPLAINED]
    rejected = (review["rejected_listed"] + review["rejected"])[-REJECTED_LIMIT:]
    stage1 = review["stage1"]
    counts = (
        ("P0", review["p0"]), ("P1", review["p1"]), ("질문", len(review["questions"])), ("소명됨", len(explained)),
        ("1단 미확인 커밋", len(stage1["unreviewed"])),
    )
    unfinished = review["incomplete"]
    headline = [INCOMPLETE_HEAD if unfinished else f"### 봇 판정: {review['verdict']}", *(f"{name} {count}" for name, count in counts if count)]
    headline += ["1단 대조 실패"] if stage1["failed"] else []
    left = open_lines(previous, new, cut)
    if review["dropped"]:
        left.append(dropped_line(review["dropped"]))
    state = {
        "round": review["round"],
        "version": review["version"],
        "sha": review["sha"],
        "verdict": review["verdict"],
        "seen": review["seen"],
        "findings": findings,
        "pre_existing": [{k: f[k] for k in ("path", "line")} for f in review["pre_existing_listed"] + review["pre_existing"]],
        "usage": review["usage"],
        "counts": review["counts"],
        "rejected": kept_rejected(rejected, cut),
        "stage1": {key: stage1[key] for key in ("unreviewed", "failed")},
        **({"incomplete": {"sha": review["head"], "reason": unfinished}} if unfinished else {}),
    }
    lines = [
        MARKER,
        " · ".join(headline),
        round_line(review),
        *cut.notice(rejected),
        *section("남은 지적", left),
        *section("1단 미확인 커밋", stage1_lines(stage1)),
        *section("질문", question_lines(review["questions"], cut)),
        *section("소명을 받아들인 지적", [line for f in explained for line in finding_lines(f, cut)]),
        *section("직접 읽을 파일", protected_lines(review["protected"])),
        *section("적용하지 못한 저장소 지시", omitted_lines(review["omitted"])),
        *section("봇이 확인하지 못한 것", unverified_lines(review, cut)),
        *section("원래 있던 결함", pre_existing_lines(review, cut)),
        *folded("검토 기록", "\n".join(record_lines(review, cut))),
        "",
        hidden_state(state),
    ]
    return "\n".join(lines) + "\n"


def render_summary(review: dict) -> str:
    """리뷰어의 결과가 하나라도 있는 실행의 요약. COMMENT_LIMIT을 넘으면 CUTS의 순서로 줄인다."""
    for cut in CUTS:
        body = summary_text(review, cut)
        if len(body) <= COMMENT_LIMIT:
            break
    return body


def result_title(state: dict) -> str:
    p0, p1 = open_counts(state["findings"])
    # 한 리뷰어만 결과를 낸 회차의 sha는 앞 회차의 것이거나 비어 있어, 그 회차가 본 커밋이 아니다
    basis = "미완료" if state["verdict"] == NO_VERDICT else f"커밋 {state['sha'][:7]} 기준"
    return f"{state['round']}회차 결과({basis}): 남은 P0 {p0} · P1 {p1}"


def shown_result(body: str, state: dict) -> str:
    """요약에서 첫머리 세 줄과 숨은 상태를 뺀 글. 앞 회차의 글을 접어 둔 미완료 요약이면 그 글이다."""
    visible = body[:body.rfind(STATE_OPEN)]
    # 봇의 글은 불렛 안에 한 줄로 적혀, 이 줄과 같은 줄을 만들지 못한다. 앞 회차의 글은 미완료 요약의 마지막 접힌 절이다.
    _, folded_before, rest = visible.partition(f"\n<summary>{result_title(state)}</summary>\n")
    if folded_before:
        return rest.rpartition("\n</details>\n")[0].strip("\n")
    return "\n".join(visible.split("\n")[3:]).strip("\n")


def render_incomplete(previous: str | None, info: dict, head: str, usage: dict, security_usage: dict | None = None) -> str:
    """봇 결과가 하나도 없는 실행의 요약. usage는 버그 리뷰의 측정 값이고, security_usage는 보안 리뷰를 기대한 실행에만 있다.

    앞 회차의 지적, 검토 커밋, seen, stage1, 판은 숨은 상태에 그대로 두고 보이는 글은 접는다.
    판을 새로 매기면 실패한 job만 다시 돌려 얻은 결과가 다른 결과에 밀린 것으로 보여 게시되지 않는다.
    """
    measured = {"bug": usage, **({"security": security_usage} if security_usage else {})}
    state = parse_state(previous) if previous else None
    result = shown_result(previous, state) if state and state["round"] else ""
    state = state or {
        "round": 0, "version": summary_version(previous), "sha": "", "verdict": NO_VERDICT, "seen": 0, "findings": [], "pre_existing": [], "usage": measured,
        "counts": {}, "rejected": [], "stage1": {"unreviewed": [], "failed": NOT_COMPARED},
    }
    reason = no_result_reason("봇이", info, usage)

    left = [finding_head(f) for f in state["findings"] if f["status"] == OPEN]
    over = f"요약이 GitHub 코멘트 상한({COMMENT_LIMIT:,}자)을 넘어 남은 지적의 위치만 적"
    shortened = "\n".join([f"{over}는다.", "", *left])
    both = "\n".join([f"{over}고 숨은 상태의 글을 줄였다.", "", *left])
    last = "\n".join([f"{over}고 숨은 상태의 글을 줄였다.{EMPTIED if state['rejected'] else ''}", "", *left])
    # 앞 회차의 글을 먼저 줄이고, 그래도 넘으면 숨은 상태의 글을 줄인다
    steps = (Cut(kept=300), Cut(kept=100), Cut(kept=30))
    for shown, cut in ((result, Cut()), (shortened, Cut()), *((both, step) for step in steps), (last, Cut(places=True))):
        findings = [kept_finding(f, cut) for f in state["findings"]]
        body = "\n".join([
            MARKER,
            INCOMPLETE_HEAD,
            unfinished_line(head, reason),
            *folded("검토 기록", "\n".join(usage_line(name, values) for name, values in measured.items())),
            *(folded(result_title(state), shown) if state["round"] else []),
            "",
            hidden_state({
                **state, "findings": findings, "rejected": kept_rejected(state["rejected"], cut), "incomplete": {"sha": head, "reason": reason},
            }),
        ]) + "\n"
        if len(body) <= COMMENT_LIMIT:
            break
    return body


def gh(*args: str, stdin: str | None = None, check: bool = True) -> str:
    # text=True는 본문의 \r을 \n으로 바꿔 diff의 줄을 가르고, UTF-8이 아닌 본문에서 멈춘다. 바이트로 받아 직접 읽는다.
    done = subprocess.run(["gh", "api", *args], input=None if stdin is None else stdin.encode("utf-8"), capture_output=True)
    if check and done.returncode != 0:
        raise RuntimeError(f"gh api {args[0]} 실패: {done.stderr.decode('utf-8', 'replace').strip()}")
    return done.stdout.decode("utf-8", "replace") if done.returncode == 0 else ""


def issue_comments(repo: str, pr: int) -> list[dict]:
    out = gh(f"repos/{repo}/issues/{pr}/comments", "--paginate", "--jq", ".[] | @json")
    # splitlines는 본문의 U+2028 같은 글자에서도 줄을 나눠 JSON을 깨뜨린다. 줄바꿈으로만 나눈다.
    return [json.loads(line) for line in out.split("\n") if line.strip()]


def posted_inlines(repo: str, pr: int) -> dict[str, str]:
    """검토 봇 계정이 단 인라인 코멘트의 키와 주소."""
    out = gh(f"repos/{repo}/pulls/{pr}/comments", "--paginate", "--jq", ".[] | @json")
    comments = written_by([json.loads(line) for line in out.split("\n") if line.strip()], BOT_LOGIN)
    return {match[1]: inline_url(json.dumps(c)) for c in comments if (match := INLINE_KEY.search(c.get("body") or ""))}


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


def is_stale(info: dict, head: str) -> bool:
    """워크플로 재실행은 원래 이벤트의 커밋으로 돈다. 그 사이 head가 바뀌었으면 옛 커밋이다."""
    return (info.get("head") or {}).get("sha") != head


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
    out = gh(f"repos/{repo}/pulls/{pr}/commits", "--paginate", "--jq", ".[] | {sha, parents: [.parents[].sha]} | @json")
    commits = {}
    for line in out.split("\n"):
        if not line.strip():
            continue
        commit = json.loads(line)
        if not all(re.fullmatch(r"[0-9a-f]{40}", sha) for sha in (commit["sha"], *commit["parents"])):
            raise ValueError(f"커밋의 SHA가 40자가 아니다: {line[:200]!r}")
        commits[commit["sha"]] = commit["parents"]
    return commits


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


# 결과를 게시하지 않는 까닭마다 로그의 첫 줄. pr-review 스킬은 "실행 전체를 다시 돌린다"가 있을 때만 다시 돌린다
UNPUBLISHED = {
    "changed": "리뷰가 읽은 요약이 바뀌어 게시하지 않는다. 실행 전체를 다시 돌린다",
    "unversioned": "PR_REVIEW_VERSION이나 PR_REVIEW_SEEN이 없거나 꼴이 맞지 않아 게시하지 않는다. 워크플로가 collect의 version과 seen을 넘기는지 확인한다",
}


def decide_post(
    info: dict, head: str, results: dict[str, dict] | None, judged: bool, current: str = NO_SUMMARY, read: str = NO_SUMMARY, made: str = "",
) -> tuple[str, dict | None]:
    """post가 할 일을 정한다. 낡은 실행이면 "stale", 리뷰어의 결과가 하나라도 있으면 "review"와 그 결과들이다.

    current는 지금 요약의 판, read는 리뷰가 읽은 판(받지 못했으면 빈 문자열), made는 이 결과로 만들 판이다.
    결과가 있는데 read가 비어 있으면 "unversioned"다. collect가 실패한 실행에는 결과와 read가 모두 없고, 그때는 견주지 않는다.
    current가 made면 이미 게시한 결과라 "posted", read도 made도 아니면 다른 결과가 먼저 게시된 것이라 "changed"다.
    결과가 없을 때 요약이 이 커밋의 판정을 보여 주고 있거나(judged) read에서 바뀌었으면 "keep", 아니면 "incomplete"다.
    결과 없는 실행이 유효한 판정을 지우지 않는다.
    """
    if is_stale(info, head):
        return "stale", None
    if results is None:
        return ("keep" if judged or read not in ("", current) else "incomplete"), None
    if not read:
        return "unversioned", results
    if current == made:
        return "posted", None
    return ("review" if current == read else "changed"), results


def unpublished_lines(results: Mapping[str, dict], head: str) -> list[str]:
    """게시하지 못한 새 P0·P1을 로그에 적을 줄. diff를 요청하지 않으므로 봇이 낸 경로를 diff의 경로로 본다."""
    paths = {f["path"] for name in REVIEWERS if name in results for f in results[name]["findings"]}
    review = build_review(results.get("bug"), None, head, paths, confirm=results.get("confirm"), security=results.get("security"))
    # 묶인 후보도 적는다. 다른 결함을 잘못 묶었으면 이 로그에만 남는다
    found = sorted(review["new"] + review["merged"], key=lambda f: GRADES.index(f["grade"]))
    lines = [f"- [{f['grade']}] {location(f['path'], f['line'])} {f['title']}" for f in found]
    if review["dropped"]:
        lines.append(dropped_line(review["dropped"]))
    return [log_line(line) for line in lines]


def log_line(text: str) -> str:
    """Actions 러너가 명령으로 읽지 않는 글. 러너는 줄 가운데의 ##[도 명령으로 읽는다."""
    return re.sub(r":(?=:)|##(?=\[)", r"\g<0> ", text)


def inline_url(response: str) -> str:
    """인라인 코멘트를 단 응답에 적힌 주소. 읽지 못하면 비어 있고 요약에 링크를 적지 않는다."""
    try:
        url = json.loads(response)["html_url"]
    except (ValueError, KeyError, TypeError):
        return ""
    return url if isinstance(url, str) and re.fullmatch(r"https://[^\s<>()]+", url) else ""


def write_summary(repo: str, pr: int, summary: dict | None, body: str) -> None:
    payload = json.dumps({"body": body})
    if summary:
        gh(f"repos/{repo}/issues/comments/{summary['id']}", "-X", "PATCH", "--input", "-", stdin=payload)
    else:
        gh(f"repos/{repo}/issues/{pr}/comments", "-X", "POST", "--input", "-", stdin=payload)


def since_patch(repo: str, state: dict | None, head: str, pr_paths: Set[str]) -> Patch:
    """이전 회차가 검토한 커밋 뒤에 바뀐 부분 가운데 PR이 바꾼 파일의 절. 이전 회차가 없거나, 비교를 받지 못하거나 읽지 못하면 비어 있다.

    비교에는 rebase로 끼어든 다른 PR의 변경도 들어 있다. pr_paths로 걸러 뺀다.
    """
    if not state or not state.get("sha"):
        return Patch()
    since = gh(f"repos/{repo}/compare/{state['sha']}...{head}", "-H", "Accept: application/vnd.github.diff", check=False)
    try:
        return Patch.parse(since).touching(pr_paths)
    except PatchError as error:
        # 비교에는 이 PR과 무관한 파일도 들어 있다. 검토를 멈추지 않고 비교하지 못한 것으로 다루면 봇은 diff.patch 전체를 본다.
        print(f"이전 회차 뒤의 diff를 읽지 못했다: {error}", file=sys.stderr)
        return Patch()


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


def collect(repo: str, pr: int, head: str, out: Path) -> int:
    info = json.loads(gh(f"repos/{repo}/pulls/{pr}"))
    if is_stale(info, head):
        set_output("skip", "true")
        print("이 실행의 커밋이 PR의 현재 head가 아니다. 옛 커밋은 검토하지 않는다.")
        return 0
    author = info["user"]["login"]
    comments = issue_comments(repo, pr)
    summary = find_previous_summary(comments)
    state = parse_state(summary["body"]) if summary else None
    # 요약의 수정 시각이 아니라 상태에 적힌 ID와 비교한다. 미완료 요약을 쓴 실행이 그 앞의 소명을 본 것으로 만들지 않는다.
    seen = latest_author_comment(comments, author)
    set_output("seen", str(seen))
    set_output("version", summary_version(summary["body"] if summary else None))
    # 1단 결과 코멘트는 seen에 들지 않는다. 빠진 회차를 채운 뒤의 재실행이 다시 대조하게 한다.
    if shows_verdict(state, head) and seen <= state["seen"] and not has_stage1_gap(state["stage1"]):
        set_output("skip", "true")
        print("이전 회차가 이 커밋을 이미 검토했고 그 뒤 작성자 코멘트가 없다. 건너뛴다.")
        return 0
    set_output("skip", "false")

    full = Patch.parse(pr_diff(repo, pr))
    write_input(out, info, comments, state, full, since_patch(repo, state, head, full.paths))
    return 0


def post(repo: str, pr: int, head: str) -> int:
    info = json.loads(gh(f"repos/{repo}/pulls/{pr}"))
    comments = issue_comments(repo, pr)
    summary = find_previous_summary(comments)
    state = parse_state(summary["body"]) if summary else None
    expected = expected_stages(os.environ)
    usage = {name: read_usage(os.environ, name) for name in STAGE_LABELS if name in expected}
    results = read_results(os.environ)
    judged = shows_verdict(state, head)
    current = summary_version(summary["body"] if summary else None)
    read, seen = os.environ.get("PR_REVIEW_VERSION", ""), os.environ.get("PR_REVIEW_SEEN", "")
    # seen이 없는데 0으로 읽으면 작성자의 소명을 모두 버린다
    if not VERSION.fullmatch(read) or not re.fullmatch(r"[0-9]+", seen):
        print("PR_REVIEW_VERSION이나 PR_REVIEW_SEEN이 없거나 꼴이 맞지 않는다.", file=sys.stderr)
        read = ""
    made = result_version(read, head, os.environ)
    action, results = decide_post(info, head, results, judged, current, read, made)
    if action == "stale":
        print("이 실행의 커밋이 PR의 현재 head가 아니다. 요약을 쓰지 않는다.")
        return 0
    if action == "keep":
        print("봇 결과가 없다. 요약이 이 커밋의 판정을 보여 주고 있거나 리뷰가 읽은 뒤 바뀌어 고치지 않는다.", file=sys.stderr)
        return 1
    if action == "posted":
        print(f"이 결과는 이미 게시했다. 요약이 이 커밋의 판정을 {'보여 준다' if judged else '보여 주지 않는다'}.")
        return 0 if judged else 1
    if action in UNPUBLISHED:
        print(f"::error::{UNPUBLISHED[action]}")
        print(*unpublished_lines(results, head), sep="\n")
        return 1
    if action == "incomplete":
        # diff를 요청하지 않는다. diff 요청이 거절되는 큰 PR이 이 경로의 대상이다.
        write_summary(repo, pr, summary, render_incomplete(summary["body"] if summary else None, info, head, usage["bug"], usage.get("security")))
        print("봇 결과가 하나도 없거나 스키마와 맞지 않는다. 미완료 요약을 썼다.", file=sys.stderr)
        return 1
    failed = next((name for name in REVIEWERS if name in expected and name not in results), None)
    incomplete = no_result_reason(f"{STAGE_LABELS[failed]}가", info, usage[failed]) if failed else ""
    seen = int(seen)
    full = Patch.parse(pr_diff(repo, pr))
    since = since_patch(repo, state, head, full.paths)
    # 인라인 코멘트를 달기 전에 끝낸다. 인라인만 달리고 요약이 빠진 채 실행 전체를 다시 돌리면 판이 달라 다시 단다.
    stage1 = compare_stage1(repo, pr, info, comments, head)
    author = (info.get("user") or {}).get("login") or ""
    explanations = "\n".join(c.get("body") or "" for c in author_comments(comments, author) if int(c.get("id") or 0) <= seen)
    review = build_review(
        results.get("bug"), state, head, full.paths, seen, since.paths, usage, read_omitted(os.environ), stage1, results.get("confirm"),
        security=results.get("security"), incomplete=incomplete, version=made, explanations=explanations,
    )

    posted = posted_inlines(repo, pr)
    for finding in review["new"]:
        if not finding["inline"]:
            continue
        key = f"{made}-{finding['id']}"
        if key in posted:
            finding["url"] = posted[key]
            continue
        payload = json.dumps(
            {"body": inline_body(finding, key), "commit_id": head, "path": finding["diff_path"], "line": finding["line"], "side": "RIGHT"}
        )
        try:
            finding["url"] = inline_url(gh(f"repos/{repo}/pulls/{pr}/comments", "-X", "POST", "--input", "-", stdin=payload))
        except RuntimeError as exc:
            print(f"{finding['id']}의 인라인 코멘트를 달지 못했다: {log_line(plain(str(exc), NOTE_LIMIT))}", file=sys.stderr)

    write_summary(repo, pr, summary, render_summary(review))
    if incomplete:
        print(f"{incomplete} 다른 리뷰어의 지적을 게시하고 미완료로 끝낸다.", file=sys.stderr)
        return 1
    print(f"판정 {review['verdict']}, 회차 {review['round']}")
    return 0


def schema_line(schema: dict) -> str:
    """워크플로가 --json-schema '<값>'으로 넣을 한 줄. ASCII만 쓰고, 셸의 작은따옴표를 닫지 않게 작은따옴표도 JSON 표기로 적는다."""
    return json.dumps(schema, separators=(",", ":")).replace("'", "\\u0027")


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


def stage(name: str, ref: str, collected: Path, out: Path) -> int:
    # 브랜치 이름이나 줄인 SHA는 실행 중에 다른 커밋을 가리킬 수 있다
    if not re.fullmatch(r"[0-9a-f]{40}", ref):
        print(f"--ref가 40자 SHA가 아니다: {ref!r}", file=sys.stderr)
        return 1
    if not collected.is_dir():
        print(f"--input 디렉터리가 없다: {collected}", file=sys.stderr)
        return 1
    try:
        changed = parse_paths((collected / CHANGED_PATHS).read_text(encoding="utf-8"))
        prompt, omitted = system_prompt(STAGES[name].prompt_files, ref, changed)
        out.write_bytes(prompt)
    except (RuntimeError, HarnessError, OSError, ValueError) as error:
        print(f"시스템 프롬프트를 만들지 못했다: {error}", file=sys.stderr)
        return 1
    # 모델 단계는 schema가 있어야 돈다. 시스템 프롬프트를 다 쓴 뒤에 써서 지시 없이 검토하지 않게 한다.
    for key, line in (("omitted", json.dumps(omitted)), ("schema", schema_line(STAGES[name].schema))):
        emit(key, line)
    return 0


def candidates(out: Path) -> int:
    # post와 다른 결과를 고르면 같은 번호가 서로 다른 지적을 가리킨다. 변수가 빠진 것을 bug로 넘겨짚지 않는다
    if not os.environ.get("PR_REVIEW_EXPECTED", "").strip():
        print("PR_REVIEW_EXPECTED가 없어 어느 결과로 후보를 만들지 알 수 없다.", file=sys.stderr)
        return 1
    results = read_results(os.environ)
    if results is None:
        print("봇 결과가 하나도 없거나 스키마와 맞지 않는다. 후보를 만들지 못했다.", file=sys.stderr)
        return 1
    listed, _ = new_candidates(results)
    items = [{key: item[key] for key in ("id", *FINDING_FIELDS, "by")} for item in listed]
    # 봇의 글에 든 짝 없는 서로게이트는 UTF-8로 적지 못한다. backslashreplace는 그것을 JSON의 \uXXXX 표기로 적는다.
    text = json.dumps(items, ensure_ascii=False, indent=2).encode("utf-8", "backslashreplace")
    try:
        (out / CANDIDATES).write_bytes(text)
    except OSError as error:
        print(f"후보를 쓰지 못했다: {error}", file=sys.stderr)
        return 1
    emit("candidates", str(len(items)))
    return 0


def last_result(record: Path) -> dict:
    """액션의 실행 기록에서 마지막 result 메시지. 기록이 없거나 읽을 수 없으면 비어 있다."""
    try:
        messages = json.loads(record.read_text(encoding="utf-8"))
    except (OSError, ValueError, RecursionError):
        return {}
    results = [m for m in messages if isinstance(m, dict) and m.get("type") == "result"] if isinstance(messages, list) else []
    return results[-1] if results else {}


def fixed_cost(cost: object) -> str | None:
    """비용을 소수 넷째 자리로 적는다. str()은 작은 값을 지수 표기로 적어 post가 받지 않는다. 숫자가 아니면 None이다."""
    try:
        numeric = isinstance(cost, (int, float)) and not isinstance(cost, bool) and math.isfinite(cost)
        return f"{cost:.4f}" if numeric else None
    except OverflowError:  # float으로 바꿀 수 없는 큰 정수
        return None


def usage() -> int:
    # 결과가 아니라 outcome으로 모델을 정한다. 결과를 내지 못한 대체 단계도 돈 단계다
    if os.environ["CLAUDE_OUTCOME"] == "skipped":
        model = ""
    elif os.environ["FALLBACK_OUTCOME"] == "skipped":
        model = os.environ["REVIEW_MODEL"]
    else:
        model = os.environ["REVIEW_FALLBACK_MODEL"]
    last = last_result(Path(os.environ["RUNNER_TEMP"]) / EXECUTION_FILE)
    values = {"model": model, "turns": last.get("num_turns"), "subtype": last.get("subtype"), "cost": fixed_cost(last.get("total_cost_usd"))}
    for name, raw in values.items():
        text = "" if raw is None else str(raw)
        # 줄바꿈이 든 값은 GITHUB_OUTPUT에 다른 output을 끼워 넣는다
        emit(name, text if re.fullmatch(r"[A-Za-z0-9._-]+", text) else "")
    return 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    commands = parser.add_subparsers(dest="command", required=True)
    collect_parser, post_parser, stage_parser, candidates_parser, _ = (
        commands.add_parser(name) for name in ("collect", "post", "stage", "candidates", "usage")
    )
    for pr_parser in (collect_parser, post_parser):
        pr_parser.add_argument("--repo", required=True)
        pr_parser.add_argument("--pr", required=True, type=int)
        pr_parser.add_argument("--head", required=True)
    collect_parser.add_argument("--out", required=True, type=Path)
    stage_parser.add_argument("--name", required=True, choices=tuple(STAGES))
    stage_parser.add_argument("--ref", required=True)
    stage_parser.add_argument("--input", required=True, type=Path)
    stage_parser.add_argument("--out", required=True, type=Path)
    candidates_parser.add_argument("--out", required=True, type=Path)
    args = parser.parse_args(argv)
    if args.command == "usage":
        return usage()
    if args.command == "candidates":
        return candidates(args.out)
    if args.command == "stage":
        return stage(args.name, args.ref, args.input, args.out)
    if args.command == "collect":
        return collect(args.repo, args.pr, args.head, args.out)
    return post(args.repo, args.pr, args.head)


if __name__ == "__main__":
    sys.exit(main())
