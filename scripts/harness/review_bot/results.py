"""모델 단계의 결과 스키마를 갖고, 워크플로가 넘긴 결과와 측정 값을 읽는다. 새 후보의 번호와 이 결과로 만들 요약의 판도 정한다."""

from __future__ import annotations

import hashlib
import json
import math
import re
from collections import Counter
from collections.abc import Mapping
from dataclasses import dataclass
from pathlib import Path

GRADES = ("P0", "P1", "P2")
OPEN, RESOLVED, EXPLAINED = "남음", "해결됨", "소명됨"
STATUSES = (RESOLVED, EXPLAINED, OPEN)  # 가벼운 것부터
NO_SUMMARY = "none"  # 요약이 없는 PR의 판
VERSION = re.compile(rf"{NO_SUMMARY}|[0-9a-f]{{16}}")
# 확인 호출이 후보마다 내는 답
KEEP, REJECT, UNFOUNDED = "유지", "기각", "근거 없음"
NEW_LIMIT = 30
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
EXECUTION_FILE = "claude-execution-output.json"  # 액션이 RUNNER_TEMP에 남기는 실행 기록
UNKNOWN = "?"
# 요약에 적는 단계 이름
STAGE_LABELS = {"bug": "버그 리뷰", "security": "보안 리뷰", "confirm": "확인"}
# 측정 값의 이름과 받아들이는 형식
USAGE_FORMATS = {
    "model": re.compile(r"[A-Za-z0-9][A-Za-z0-9._\-]{0,59}"),
    "turns": re.compile(r"[0-9]{1,4}"),
    "max_turns": re.compile(r"[0-9]{1,4}"),
    "subtype": re.compile(r"[a-z][a-z_]{0,39}"),
    "cost": re.compile(r"[0-9]{1,6}(\.[0-9]{1,20})?"),
}


def digest(text: str) -> str:
    return hashlib.sha256(text.encode("utf-8", "replace")).hexdigest()[:16]


def read_usage(env: Mapping[str, str], stage_name: str) -> dict:
    """단계 하나의 측정 값. 환경 변수의 이름은 PR_REVIEW_MODEL, PR_REVIEW_CONFIRM_MODEL 꼴이고, 버그 리뷰만 단계 이름이 없다.

    없거나 형식이 맞지 않는 값은 UNKNOWN이다.
    """
    prefix = "PR_REVIEW_" if stage_name == "bug" else f"PR_REVIEW_{stage_name.upper()}_"
    given = {name: env.get(prefix + name.upper(), "") for name in USAGE_FORMATS}
    return {name: value if USAGE_FORMATS[name].fullmatch(value) else UNKNOWN for name, value in given.items()}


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
    """결과를 기대하는 단계. PR_REVIEW_EXPECTED에 쉼표로 나눠 적혀 있고, bug는 적히지 않아도 기대한다."""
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
        for f in results[name]["findings"] if f["grade"] in ("P0", "P1")
    ]
    serious.sort(key=lambda f: GRADES.index(f["grade"]))
    return [{**f, "id": f"C{number}"} for number, f in enumerate(serious[:NEW_LIMIT], 1)], Counter(f["by"][0] for f in serious)


def schema_line(schema: dict) -> str:
    """워크플로가 --json-schema '<값>'으로 넣을 한 줄. ASCII만 쓰고, 셸의 작은따옴표를 닫지 않게 작은따옴표도 JSON 표기로 적는다."""
    return json.dumps(schema, separators=(",", ":")).replace("'", "\\u0027")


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
