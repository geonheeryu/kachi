#!/usr/bin/env python3
"""PR 검토 봇(2단)의 입력을 모으고, 봇이 낸 구조화 결과를 검증해 코멘트로 쓴다.

봇은 코멘트 도구와 셸 없이 파일만 읽고 검토 결과를 JSON으로 출력한다. 회차, 지적 번호, 판정, 게시 범위는
봇이 아니라 이 스크립트가 정한다. 규칙의 원본은 .agents/pr-review-common.md다.

  collect  PR 정보, 작성자 코멘트, 이전 지적, diff를 --out 디렉터리에 쓴다. GITHUB_OUTPUT에 seen(작성자 코멘트의 최대 ID)을 쓴다.
           이전 회차가 검토한 커밋과 head가 같고 그 뒤 작성자 코멘트가 없으면 skip=true를 쓴다.
  post     환경 변수의 봇 결과(JSON)를 검증해 인라인 코멘트와 요약 1개를 쓴다. PR_REVIEW_SEEN은 상태에 적는다.
           결과는 PR_REVIEW_RESULT(bug), PR_REVIEW_RESULT_SECURITY, PR_REVIEW_RESULT_CONFIRM에서 읽는다.
           PR_REVIEW_EXPECTED(쉼표로 나눈 bug, security, confirm)에 적힌 결과와 bug가 모두 있어야 한다. 지적은 bug 결과로만 만든다.
           PR_REVIEW_MODEL, PR_REVIEW_TURNS, PR_REVIEW_MAX_TURNS, PR_REVIEW_SUBTYPE, PR_REVIEW_COST는 판정 줄 끝에 적는다.
           봇 결과가 없으면 이전 요약의 판정 줄만 미완료로 고친다. 요약이 이미 이 커밋의 판정을 담고 있으면 고치지 않는다.
           실행의 커밋이 PR의 head가 아니면 쓰지 않는다.

Usage: python3 scripts/harness/pr_review.py collect --repo O/R --pr N --head SHA --out DIR
       python3 scripts/harness/pr_review.py post --repo O/R --pr N --head SHA
exit 0 완료, 1 봇 결과가 없거나 JSON 객체가 아님
"""
from __future__ import annotations

import argparse
import json
import os
import re
import shutil
import subprocess
import sys
from collections.abc import Mapping, Set
from dataclasses import dataclass
from pathlib import Path

MARKER = "<!-- pr-review-bot -->"
STAGE1_MARKER = "<!-- stage1-review -->"
STATE_OPEN = "<!-- pr-review-state"
BOT_LOGIN = "github-actions[bot]"
GRADES = ("P0", "P1", "P2")
OPEN, RESOLVED, EXPLAINED = "남음", "해결됨", "소명됨"
STATUSES = (OPEN, RESOLVED, EXPLAINED)
MAX_ROUND = 2
INCOMPLETE_VERDICT = "판정: 판정 없음 · 범위: 미완료"
INCOMPLETE_REASON = "봇 결과가 없다("
INLINE_LIMIT = 10
NEW_LIMIT = 30
TEXT_LIMIT = 1200
PATH_LIMIT = 300
RULE_LIMIT = 200
KIND_LIMIT = 40
PRE_EXISTING_LIMIT = 5
RESULT_VARIABLES = {
    "bug": "PR_REVIEW_RESULT",
    "security": "PR_REVIEW_RESULT_SECURITY",
    "confirm": "PR_REVIEW_RESULT_CONFIRM",
}
UNKNOWN = "?"
# 측정 값의 이름, 환경 변수, 받아들이는 형식
USAGE_VARIABLES = (
    ("model", "PR_REVIEW_MODEL", re.compile(r"[A-Za-z0-9][A-Za-z0-9._\-]{0,59}")),
    ("turns", "PR_REVIEW_TURNS", re.compile(r"[0-9]{1,4}")),
    ("max_turns", "PR_REVIEW_MAX_TURNS", re.compile(r"[0-9]{1,4}")),
    ("subtype", "PR_REVIEW_SUBTYPE", re.compile(r"[a-z][a-z_]{0,39}")),
    ("cost", "PR_REVIEW_COST", re.compile(r"[0-9]{1,6}(\.[0-9]{1,20})?")),
)
PROTECTED_PATHS = (
    ".github/workflows/pr-review.yml",
    ".github/workflows/pr-risk.yml",
    ".github/workflows/ci.yml",
    "harness.json",
    ".agents/pr-review-common.md",
    ".agents/pr-review-exclusions.md",
    ".agents/pr-risk-rules.json",
    ".agents/code-review-guideline.md",
    ".agents/skills/pr-review/SKILL.md",
    ".claude/agents/pr-guideline-reviewer.md",
    ".claude/agents/pr-defect-reviewer.md",
    ".claude/settings.json",
    "scripts/harness/pr_review.py",
    "scripts/harness/pr_risk.py",
    "scripts/harness/hooks/pre_tool_use.py",
    "scripts/harness/hooks/stop.py",
    "scripts/harness/githooks/pre-commit",
    "scripts/harness/githooks/pre-push",
    "REVIEW.md",
    ".github/REVIEW.md",
    "notification-core/REVIEW.md",
    "notification-worker/REVIEW.md",
    "ai-service/REVIEW.md",
)
SECRET_PATTERNS = (
    re.compile(r"sk-ant-[A-Za-z0-9_\-]{8,}"),
    re.compile(r"gh[pousr]_[A-Za-z0-9]{20,}"),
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
    # seen이나 pre_existing이 없는 주석은 상태로 읽지 않는다. 그 PR은 1회차부터 다시 시작한다.
    if not isinstance(state, dict) or type(state.get("seen")) is not int or not isinstance(state.get("pre_existing"), list):
        return None
    return state


def find_previous_summary(comments: list[dict]) -> dict | None:
    """검토 봇 계정이 쓴 마지막 요약. 다른 계정이 marker를 흉내 낸 코멘트는 무시한다."""
    for comment in reversed(comments):
        login = (comment.get("user") or {}).get("login")
        if login == BOT_LOGIN and (comment.get("body") or "").startswith(MARKER):
            return comment
    return None


def shows_verdict(summary: dict | None, head: str) -> bool:
    """요약이 이 커밋의 판정을 보여 주는가. 판정 줄이 미완료면 상태의 커밋이 같아도 아니다."""
    body = summary["body"] if summary else ""
    state = parse_state(body)
    incomplete = any(line.startswith(INCOMPLETE_VERDICT) for line in body.split("\n")[1:2])
    return bool(state) and state.get("sha") == head and not incomplete


def next_round(state: dict | None) -> int:
    return int(state["round"]) + 1 if state else 1


def read_usage(env: Mapping[str, str]) -> dict:
    """실행의 측정 값. 없거나 형식이 맞지 않는 값은 UNKNOWN이다."""
    usage = {}
    for name, variable, pattern in USAGE_VARIABLES:
        value = env.get(variable, "")
        usage[name] = value if pattern.fullmatch(value) else UNKNOWN
    return usage


def usage_tail(usage: dict) -> str:
    return (
        f" · 모델 {usage['model']} · 턴 {usage['turns']}/{usage['max_turns']}"
        f" · 종료 {usage['subtype']} · 비용 ${usage['cost']}"
    )


def read_results(env: Mapping[str, str]) -> dict[str, dict] | None:
    """기대한 결과를 모두 읽는다. 하나라도 없거나 JSON 객체가 아니거나 모르는 이름이면 None이다. bug는 늘 기대한다."""
    names = {"bug"} | {name.strip() for name in env.get("PR_REVIEW_EXPECTED", "").split(",") if name.strip()}
    results = {}
    for name in names:
        try:
            value = json.loads(env.get(RESULT_VARIABLES.get(name, ""), ""))
        except ValueError:
            return None
        if not isinstance(value, dict):
            return None
        results[name] = value
    return results


def select_pre_existing(items: object, state: dict | None, since_paths: Set[str], pr_paths: Set[str]) -> tuple[list[dict], int]:
    """요약에 새로 적을 원래 있던 결함과 적지 못한 건수.

    앞 회차에 적은 위치(경로와 줄)는 다시 적지 않는다. 2회차부터는 이전 회차 뒤에 바뀐 파일(since_paths)의 것만 적는다.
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
        if state and raw_path not in since_paths:
            continue
        known.add((path, line))
        kept.append({"path": path, "line": line, "text": clean(item.get("text", ""))})
    room = max(PRE_EXISTING_LIMIT - len(listed), 0)
    return kept[:room], len(kept[room:])


def build_review(
    result: dict,
    state: dict | None,
    head: str,
    pr_paths: set[str],
    seen: int = 0,
    since_paths: set[str] = frozenset(),
    usage: dict | None = None,
) -> dict:
    """봇 결과와 이전 상태로 이번 회차의 지적 목록, 판정, 게시 대상을 정한다.

    seen은 봇이 읽은 작성자 코멘트의 최대 ID, since_paths는 이전 회차 뒤에 바뀐 파일, usage는 실행의 측정 값이다.
    """
    round_no = next_round(state)
    previous = [dict(f) for f in (state or {}).get("findings", [])]
    updates = {u.get("id"): u for u in (result.get("previous") or []) if isinstance(u, dict)}
    for finding in previous:
        update = updates.get(finding["id"])
        if finding["status"] == RESOLVED or not update or update.get("status") not in STATUSES:
            continue
        status, note = update["status"], clean(update.get("note", ""), 400)
        if finding["grade"] == "P0" and status == EXPLAINED:
            status, note = OPEN, "P0은 소명으로 내려가지 않는다"
        finding["status"], finding["note"] = status, note

    new, p2_count, dropped = [], 0, 0
    raw = [f for f in (result.get("findings") or []) if isinstance(f, dict) and f.get("grade") in GRADES]
    raw.sort(key=lambda f: GRADES.index(f["grade"]))
    for item in raw:
        if item["grade"] == "P2":
            p2_count += 1
            continue
        if len(new) >= NEW_LIMIT:
            dropped += 1
            continue
        path = str(item.get("path", ""))
        line = item.get("line") if isinstance(item.get("line"), int) else 0
        new.append({
            "id": f"R{round_no}-{len(new) + 1}",
            "grade": item["grade"],
            "path": written_path(path, pr_paths),
            # 인라인 코멘트의 위치로 보낼 경로. path는 다듬은 글일 수 있어 실제 경로와 다를 수 있다.
            "diff_path": path,
            "line": line,
            "text": clean(item.get("text", "")),
            "rule": clean(item.get("rule") or "", RULE_LIMIT),
            "kind": clean(item.get("kind") or "", KIND_LIMIT),
            "status": OPEN,
            "note": "",
            "inline": path in pr_paths and line > 0,
        })
    for index, finding in enumerate([f for f in new if f["inline"]]):
        finding["inline"] = index < INLINE_LIMIT

    questions = [clean(q) for q in (result.get("questions") or []) if str(q).strip()][:NEW_LIMIT]
    touched = sorted(pr_paths & set(PROTECTED_PATHS))
    if touched:
        questions.insert(0, "이 PR이 리뷰 기준이나 차단 장치를 바꾼다. 사람이 직접 읽어야 한다: " + ", ".join(touched))
    everything = previous + new
    still_open = [f for f in everything if f["status"] == OPEN]
    p0 = sum(1 for f in still_open if f["grade"] == "P0")
    p1 = sum(1 for f in still_open if f["grade"] == "P1")
    verdict = "차단" if p0 else "수정 필요" if p1 else "통과"
    pre_existing, pre_existing_dropped = select_pre_existing(result.get("pre_existing"), state, since_paths, pr_paths)
    return {
        "round": round_no,
        "head": head,
        "seen": seen,
        "verdict": verdict,
        "p0": p0,
        "p1": p1,
        "p2": p2_count,
        "dropped": dropped,
        "previous": previous,
        "new": new,
        "pre_existing": pre_existing,
        "pre_existing_dropped": pre_existing_dropped,
        "pre_existing_listed": [dict(f) for f in (state or {}).get("pre_existing", [])],
        "usage": usage or read_usage({}),
        "questions": questions,
        "reviewed": clean(result.get("reviewed", "")),
        "not_reviewed": clean(result.get("not_reviewed", "")),
    }


def finding_line(finding: dict) -> str:
    where = location(finding["path"], finding["line"])
    tail = f" · 규칙 {finding['rule']}" if finding["rule"] else ""
    tail += f" · 종류 {finding['kind']}" if finding["kind"] else ""
    return f"- [{finding['grade']}] {finding['id']} {where} {finding['text']}{tail}"


def render_summary(review: dict) -> str:
    previous, new = review["previous"], review["new"]
    explained = [f for f in previous if f["status"] == EXPLAINED]
    counts = {s: sum(1 for f in previous if f["status"] == s) for s in STATUSES}
    lines = [
        MARKER,
        f"판정: {review['verdict']} · 범위: 전체 · 회차 {review['round']} · 검토 커밋 {review['head'][:7]}"
        f" · P0 {review['p0']} · P1 {review['p1']} · P2 {review['p2']}"
        f" · 질문 {len(review['questions'])} · 소명됨 {len(explained)}{usage_tail(review['usage'])}",
        "",
        "이 판정은 봇의 판정이고 사람의 승인을 대신하지 않는다.",
    ]
    if review["round"] > MAX_ROUND and any(f["status"] == OPEN for f in previous):
        lines.append(f"회차가 {MAX_ROUND}를 넘었다. 이전 지적 가운데 남은 것은 더 왕복하지 않고 사람이 확인한다.")
    lines += ["", "**새 지적**"]
    lines += [finding_line(f) + ("" if f["inline"] else " (인라인 없음)") for f in new] or ["없음"]
    lines += ["", f"**이전 지적** 해결됨 {counts[RESOLVED]} · 소명됨 {counts[EXPLAINED]} · 남음 {counts[OPEN]}"]
    lines += [f"{finding_line(f)} / {f['status']}" for f in previous if f["status"] != EXPLAINED] or ["없음"]
    lines += ["", "**소명됨**"]
    lines += [f"{finding_line(f)} / 소명: {f['note']}" for f in explained] or ["없음"]
    lines += ["", "**원래 있던 결함**"]
    lines += [f"- {location(f['path'], f['line'])} {f['text']}" for f in review["pre_existing"]]
    if review["pre_existing_listed"]:
        lines.append("앞 회차에 적은 위치(줄 번호는 적은 회차의 커밋 기준): " + ", ".join(location(f["path"], f["line"]) for f in review["pre_existing_listed"]))
    if not review["pre_existing"] and not review["pre_existing_listed"]:
        lines.append("없음")
    if review["pre_existing_dropped"]:
        lines.append(f"PR당 {PRE_EXISTING_LIMIT}건을 넘어 {review['pre_existing_dropped']}건은 적지 않았다.")
    lines += ["", "**질문**"]
    lines += [f"- {q}" for q in review["questions"]] or ["없음"]
    lines += ["", f"본 범위: {review['reviewed'] or '적지 않음'}", f"못 본 범위: {review['not_reviewed'] or '적지 않음'}"]
    if review["p2"]:
        lines.append(f"P2 {review['p2']}건은 게시하지 않았다.")
    if review["dropped"]:
        lines.append(f"새 지적이 {NEW_LIMIT}건을 넘어 {review['dropped']}건은 게시하지 않았다.")
    state = {
        "round": review["round"],
        "sha": review["head"],
        "seen": review["seen"],
        "findings": [
            {k: f[k] for k in ("id", "grade", "path", "line", "text", "rule", "kind", "status", "note")}
            for f in previous + new
        ],
        "pre_existing": [{k: f[k] for k in ("path", "line")} for f in review["pre_existing_listed"] + review["pre_existing"]],
        "usage": review["usage"],
    }
    encoded = json.dumps(state, ensure_ascii=False).replace("<", "\\u003c").replace(">", "\\u003e")
    lines += ["", f"{STATE_OPEN} {encoded} -->"]
    return "\n".join(lines) + "\n"


def render_incomplete(previous: str | None, info: dict, head: str, usage: dict) -> str:
    """봇 결과가 없는 실행의 요약. 이전 요약에서 판정 줄과 사유 줄만 바꾸고 나머지 줄과 끝의 숨은 주석은 그대로 둔다."""
    state = parse_state(previous) if previous else None
    where = f"회차 {state.get('round')} · 검토 커밋 {str(state.get('sha'))[:7]}" if state else "회차 0 · 검토 커밋 없음"
    where += usage_tail(usage)
    changed = int(info.get("additions") or 0) + int(info.get("deletions") or 0)
    reason = f"{INCOMPLETE_REASON}파일 {int(info.get('changed_files') or 0)}개, {changed}줄). 실행 커밋 {head[:7]}."
    if not previous:
        return "\n".join([MARKER, f"{INCOMPLETE_VERDICT} · {where}", reason]) + "\n"
    lines = previous.split("\n")
    rest = lines[2:]
    if rest and rest[0].startswith(INCOMPLETE_REASON):
        rest = rest[1:]
    return "\n".join([lines[0], f"{INCOMPLETE_VERDICT} · {where}", reason, *rest])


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


def pr_diff(repo: str, pr: int) -> str:
    return gh(f"repos/{repo}/pulls/{pr}", "-H", "Accept: application/vnd.github.diff")


def set_output(name: str, value: str) -> None:
    path = os.environ.get("GITHUB_OUTPUT")
    if path:
        with open(path, "a", encoding="utf-8") as handle:
            handle.write(f"{name}={value}\n")


def is_stale(info: dict, head: str) -> bool:
    """워크플로 재실행은 원래 이벤트의 커밋으로 돈다. 그 사이 head가 바뀌었으면 옛 커밋이다."""
    return (info.get("head") or {}).get("sha") != head


def author_comments(comments: list[dict], author: str) -> list[dict]:
    """PR 작성자가 쓴 일반 코멘트. 첫 줄이 STAGE1_MARKER인 1단 결과 코멘트는 작성 세션의 기록이라 뺀다."""
    return [
        c for c in comments
        if (c.get("user") or {}).get("login") == author
        and (c.get("body") or "").split("\n", 1)[0].strip() != STAGE1_MARKER
    ]


def latest_author_comment(comments: list[dict], author: str) -> int:
    """PR 작성자가 쓴 일반 코멘트의 최대 ID. 없으면 0이다."""
    return max((int(c.get("id") or 0) for c in author_comments(comments, author)), default=0)


def decide_post(info: dict, head: str, results: dict[str, dict] | None, judged: bool) -> tuple[str, dict | None]:
    """post가 할 일을 정한다. 낡은 실행이면 "stale", 기대한 봇 결과가 모두 있으면 "review"와 bug 결과다.

    결과가 없을 때 요약이 이 커밋의 판정을 보여 주고 있으면(judged) "keep", 아니면 "incomplete"다.
    결과 없는 실행이 유효한 판정을 지우지 않는다.
    """
    if is_stale(info, head):
        return "stale", None
    if results is not None:
        return "review", results["bug"]
    return ("keep" if judged else "incomplete"), None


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
    if shows_verdict(summary, head) and seen <= state["seen"]:
        set_output("skip", "true")
        print("이전 회차가 이 커밋을 이미 검토했고 그 뒤 작성자 코멘트가 없다. 건너뛴다.")
        return 0
    set_output("skip", "false")

    # PR이 같은 이름의 디렉터리를 커밋해 두었을 수 있다. 입력은 이 스크립트가 쓴 것만 남긴다.
    shutil.rmtree(out, ignore_errors=True)
    out.mkdir(parents=True)
    (out / "pr.md").write_text(
        f"작성자: {author}\n회차: {next_round(state)}\n제목: {info.get('title', '')}\n\n{info.get('body') or ''}\n",
        encoding="utf-8",
    )
    mine = author_comments(comments, author)
    (out / "author-comments.md").write_text(
        "\n\n".join(f"## {c['created_at']}\n\n{c.get('body') or ''}" for c in mine) or "없음\n", encoding="utf-8"
    )
    carried = [f for f in (state or {}).get("findings", []) if f.get("status") != RESOLVED]
    (out / "previous.json").write_text(json.dumps(carried, ensure_ascii=False, indent=2), encoding="utf-8")
    full = Patch.parse(pr_diff(repo, pr))
    (out / "diff.patch").write_text(full.unquoted(), encoding="utf-8")
    since = since_patch(repo, state, head, full.paths)
    if since.files:
        (out / "diff-since-last.patch").write_text(since.unquoted(), encoding="utf-8")
    return 0


def post(repo: str, pr: int, head: str) -> int:
    info = json.loads(gh(f"repos/{repo}/pulls/{pr}"))
    summary = find_previous_summary(issue_comments(repo, pr))
    state = parse_state(summary["body"]) if summary else None
    usage = read_usage(os.environ)
    action, result = decide_post(info, head, read_results(os.environ), shows_verdict(summary, head))
    if action == "stale":
        print("이 실행의 커밋이 PR의 현재 head가 아니다. 요약을 쓰지 않는다.")
        return 0
    if action == "keep":
        print("봇 결과가 없다. 요약이 이 커밋의 판정을 보여 주고 있어 고치지 않는다.", file=sys.stderr)
        return 1
    if action == "incomplete":
        # diff를 요청하지 않는다. diff 요청이 거절되는 큰 PR이 이 경로의 대상이다.
        write_summary(repo, pr, summary, render_incomplete(summary["body"] if summary else None, info, head, usage))
        print("기대한 봇 결과가 없거나 JSON 객체가 아니다. 미완료 요약을 썼다.", file=sys.stderr)
        return 1
    raw_seen = os.environ.get("PR_REVIEW_SEEN", "")
    seen = int(raw_seen) if re.fullmatch(r"[0-9]+", raw_seen) else 0
    full = Patch.parse(pr_diff(repo, pr))
    since = since_patch(repo, state, head, full.paths)
    review = build_review(result, state, head, full.paths, seen, since.paths, usage)

    for finding in review["new"]:
        if not finding["inline"]:
            continue
        body = f"[{finding['grade']}] {finding['id']} {finding['text']}"
        payload = json.dumps(
            {"body": body, "commit_id": head, "path": finding["diff_path"], "line": finding["line"], "side": "RIGHT"}
        )
        if not gh(f"repos/{repo}/pulls/{pr}/comments", "-X", "POST", "--input", "-", stdin=payload, check=False):
            finding["inline"] = False

    write_summary(repo, pr, summary, render_summary(review))
    print(f"판정 {review['verdict']}, 회차 {review['round']}")
    return 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("command", choices=("collect", "post"))
    parser.add_argument("--repo", required=True)
    parser.add_argument("--pr", required=True, type=int)
    parser.add_argument("--head", required=True)
    parser.add_argument("--out", type=Path)
    args = parser.parse_args(argv)
    if args.command == "collect":
        if not args.out:
            parser.error("collect에는 --out이 필요하다")
        return collect(args.repo, args.pr, args.head, args.out)
    return post(args.repo, args.pr, args.head)


if __name__ == "__main__":
    sys.exit(main())
