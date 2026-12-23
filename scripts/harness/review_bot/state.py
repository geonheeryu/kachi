"""검토 봇의 요약을 찾아 그 숨은 상태와 판을 읽는다. 그 판으로 post가 할 일을 정한다."""

from __future__ import annotations

import json
from collections.abc import Mapping

import github_api
from review_bot.results import NO_SUMMARY, RESOLVED, VERSION, digest

MARKER = "<!-- pr-review-bot -->"
STATE_OPEN = "<!-- pr-review-state"
# 숨은 상태와 그 안의 stage1에 꼭 있는 필드. 하나라도 없는 주석은 상태로 읽지 않고, 그 PR은 1회차부터 다시 시작한다
STATE_FIELDS = {"seen": int, "pre_existing": list, "verdict": str, "stage1": dict, "counts": dict, "rejected": list, "version": str}
STAGE1_FIELDS = {"unreviewed": list, "failed": str}


def has_fields(value: object, fields: Mapping[str, type]) -> bool:
    # bool은 int의 하위 클래스라 isinstance로는 걸러지지 않는다
    return isinstance(value, dict) and all(type(value.get(name)) is kind for name, kind in fields.items())


def parse_state(body: str) -> dict | None:
    """요약의 숨은 상태. 없거나 읽을 수 없으면 None이다."""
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
    if not has_fields(state, STATE_FIELDS) or not has_fields(state["stage1"], STAGE1_FIELDS) or not VERSION.fullmatch(state["version"]):
        return None
    # 해결되지 않은 지적은 요약과 previous.json에 글을 다시 적고, by의 리뷰어에게서 답을 받고, open_at으로 해결됨을 받을지 정한다.
    # 필드가 하나라도 없으면 1회차부터 다시 센다.
    left = [f for f in state.get("findings", []) if f.get("status") != RESOLVED]
    if not all(name in f for f in left for name in ("title", "when", "why", "by", "open_at")):
        return None
    return state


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
        if login == github_api.BOT_LOGIN and (comment.get("body") or "").startswith(MARKER):
            return comment
    return None


def read_summary(comments: list[dict]) -> tuple[dict | None, dict | None, str]:
    """검토 봇의 요약 코멘트, 그 숨은 상태, 판. 요약이 없으면 코멘트와 상태가 None이다."""
    summary = find_previous_summary(comments)
    if summary is None:
        return None, None, NO_SUMMARY
    return summary, parse_state(summary["body"]), summary_version(summary["body"])


def shows_verdict(state: dict | None, head: str) -> bool:
    """요약이 이 커밋의 판정을 보여 주는가. 미완료 표시가 있으면 상태의 커밋이 같아도 아니다."""
    return bool(state) and state.get("sha") == head and not state.get("incomplete")


def has_stage1_gap(stage1: dict) -> bool:
    """1단 미확인 커밋이 있거나 대조하지 못했는가."""
    return bool(stage1["unreviewed"] or stage1["failed"])


def next_round(state: dict | None) -> int:
    return int(state["round"]) + 1 if state else 1


def hidden_state(state: dict) -> str:
    # 지적 120건이면 구분자의 빈칸만 수천 자다. 상한에서 줄일 글을 늘리지 않게 뺀다
    encoded = json.dumps(state, ensure_ascii=False, separators=(",", ":")).replace("<", "\\u003c").replace(">", "\\u003e")
    return f"{STATE_OPEN} {encoded} -->"


def is_stale(info: dict, head: str) -> bool:
    """워크플로 재실행은 원래 이벤트의 커밋으로 돈다. 그 사이 head가 바뀌었으면 옛 커밋이다."""
    return (info.get("head") or {}).get("sha") != head


# 결과를 게시하지 않는 까닭마다 로그의 첫 줄. pr-review 스킬은 "실행 전체를 다시 돌린다"가 있을 때만 다시 돌린다
UNPUBLISHED = {
    "changed": "리뷰가 읽은 요약이 바뀌어 게시하지 않는다. 실행 전체를 다시 돌린다",
    "unversioned": "PR_REVIEW_VERSION이나 PR_REVIEW_SEEN이 없거나 꼴이 맞지 않아 게시하지 않는다. 워크플로가 collect의 version과 seen을 넘기는지 확인한다",
}


def decide_post(info: dict, head: str, results: dict[str, dict] | None, judged: bool, current: str, read: str, made: str) -> str:
    """post가 할 일을 정한다. 낡은 실행이면 "stale", 리뷰어의 결과가 하나라도 있으면 "review"다.

    current는 지금 요약의 판, read는 리뷰가 읽은 판(받지 못했으면 빈 문자열), made는 이 결과로 만들 판이다.
    결과가 있는데 read가 비어 있으면 "unversioned"다. collect가 실패한 실행에는 결과와 read가 모두 없고, 그때는 견주지 않는다.
    current가 made면 이미 게시한 결과라 "posted", read도 made도 아니면 다른 결과가 먼저 게시된 것이라 "changed"다.
    결과가 없을 때 요약이 이 커밋의 판정을 보여 주고 있거나(judged) read에서 바뀌었으면 "keep", 아니면 "incomplete"다.
    결과 없는 실행이 유효한 판정을 지우지 않는다.
    """
    if is_stale(info, head):
        return "stale"
    if results is None:
        return "keep" if judged or read not in ("", current) else "incomplete"
    if not read:
        return "unversioned"
    if current == made:
        return "posted"
    return "review" if current == read else "changed"
