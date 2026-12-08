#!/usr/bin/env python3
"""PR 검토 봇(2단)의 입력을 모으고, 봇이 낸 구조화 결과를 검증해 코멘트로 쓴다.

봇은 코멘트 도구와 셸 없이 파일만 읽고 JSON을 낸다. 회차, 지적 번호, 판정, 범위, 위험 등급, 레이블은
봇이 아니라 이 스크립트가 정한다. 규칙의 원본은 .agents/pr-review-common.md이고,
위험 등급의 규칙은 .agents/pr-risk-rules.json, 결정은 docs/decisions/041-pr-위험-등급과-레이블.md다.

  collect  PR 정보, 작성자 코멘트, 이전 지적, diff를 --out 디렉터리에 쓴다.
           이전 회차가 검토한 커밋과 head가 같고 그 뒤 작성자 코멘트가 없으면 GITHUB_OUTPUT에 skip=true를 쓴다.
           작성자 코멘트의 가장 큰 ID를 GITHUB_OUTPUT의 reviewed_comment_id로 쓴다.
           파일 수나 줄 수가 크기 기준을 넘거나 GitHub이 diff를 거절하면 oversized=true를 쓴다.
           결함 이력에서 PR 경로와 글롭이 맞는 줄을 시스템 프롬프트 파일 끝에 붙인다.
  post     환경 변수 PR_REVIEW_RESULT(봇의 JSON)를 검증해 인라인 코멘트와 요약 1개를 쓴다.
           결과가 없거나 형식이 다르면 범위 "미완료"로 요약을 쓰고 회차를 올리지 않는다.
           PR_REVIEW_SKIP=true이거나, 결과가 없어도 collect의 건너뛰기 조건에 맞으면 회차와 지적을 그대로 두고 요약만 다시 쓴다.
           크기 기준을 넘은 PR은 범위 "범위 밖(크기)"로 회차를 올린다.
           매 실행 위험 등급을 다시 계산해 요약과 레이블(risk:*, review:needs-decision)을 고친다.
           이 실행의 커밋이 PR의 현재 head가 아니면 아무것도 쓰지 않는다.

Usage: python3 scripts/harness/pr_review.py collect --repo O/R --pr N --head SHA --out DIR
              [--rules JSON] [--defect-history MD --system-prompt MD]
       python3 scripts/harness/pr_review.py post --repo O/R --pr N --head SHA [--rules JSON]
exit 0 완료
"""
from __future__ import annotations

import argparse
import json
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path
from urllib.parse import quote

sys.path.insert(0, str(Path(__file__).resolve().parent))

import pr_risk  # noqa: E402

MARKER = "<!-- pr-review-bot -->"
STATE_OPEN = "<!-- pr-review-state"
BOT_LOGIN = "github-actions[bot]"
GRADES = ("P0", "P1", "P2")
OPEN, RESOLVED, EXPLAINED = "남음", "해결됨", "소명됨"
STATUSES = (OPEN, RESOLVED, EXPLAINED)
SCOPE_FULL, SCOPE_OVERSIZED, SCOPE_INCOMPLETE = "전체", "범위 밖(크기)", "미완료"
SCOPES = (SCOPE_FULL, SCOPE_OVERSIZED, SCOPE_INCOMPLETE)
NO_VERDICT = "판정 없음"
MAX_ROUND = 2
INLINE_LIMIT = 10
NEW_LIMIT = 30
TEXT_LIMIT = 1200
# GitHub 코멘트 본문 상한은 65,536자다. 넘으면 요약을 쓰지 못하고 옛 커밋의 요약이 남는다.
SUMMARY_LIMIT = 60000
SHORTEN_STEPS = (300, 100, 0)
RISK_LABELS = tuple(f"risk:{tier}" for tier in pr_risk.TIERS)
DECISION_LABEL = "review:needs-decision"
MANAGED_LABELS = RISK_LABELS + (DECISION_LABEL,)
CONFIRM_HEAD = "[확인 필요]"
READ_LIST_LIMIT = 10
HISTORY_HEADING = "## 이 PR 경로의 결함 이력"
# GitHub이 큰 diff를 거절할 때의 응답. 상태 406과 too_large 오류 코드다.
DIFF_TOO_LARGE = re.compile(r"too_large|HTTP 406|maximum number of (?:files|lines)", re.I)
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
    one_line = " ".join(str(text).split())
    # 봇이 낸 글이 요약의 숨은 상태 주석이나 HTML로 읽히지 않게 한다
    return redact(one_line)[:limit].replace("<", "&lt;").replace(">", "&gt;")


def patch_paths(patch: str) -> set[str]:
    """diff가 건드린 경로. 이름을 바꾼 파일은 옛 경로와 새 경로가 모두 든다."""
    paths: set[str] = set()
    for m in re.finditer(r"^diff --git a/(.+?) b/(.+)$", patch, re.M):
        paths.update(m.groups())
    return paths


def filter_patch(patch: str, paths: set[str]) -> str:
    """paths에 있는 파일의 절만 남긴다. rebase로 끼어든 다른 PR의 변경을 뺀다."""
    sections = re.split(r"(?m)^(?=diff --git )", patch)
    kept = []
    for section in sections:
        m = re.match(r"diff --git a/(.+?) b/(.+)\n", section)
        if m and (m.group(1) in paths or m.group(2) in paths):
            kept.append(section)
    return "".join(kept)


def validate_result(raw: str) -> dict | None:
    """봇 결과가 스키마의 필수 필드를 갖추고 선택 필드의 형식이 맞을 때만 돌려준다. 아니면 None(범위 미완료)."""
    try:
        result = json.loads(raw or "")
    except json.JSONDecodeError:
        return None
    if not isinstance(result, dict):
        return None
    if not all(isinstance(result.get(k), list) for k in ("findings", "previous", "questions")):
        return None
    if not all(isinstance(result.get(k), str) for k in ("reviewed", "not_reviewed")):
        return None
    if "intent" in result and not valid_intent(result["intent"]):
        return None
    if "risk_escalations" in result and not valid_escalations(result["risk_escalations"]):
        return None
    return result


def valid_intent(intent: object) -> bool:
    return (
        isinstance(intent, dict)
        and isinstance(intent.get("summary"), str)
        and isinstance(intent.get("clear"), bool)
        and isinstance(intent.get("unexplained_paths"), list)
        and all(isinstance(p, str) for p in intent["unexplained_paths"])
    )


def valid_escalations(items: object) -> bool:
    return isinstance(items, list) and all(
        isinstance(i, dict) and isinstance(i.get("path"), str) and isinstance(i.get("reason"), str) for i in items
    )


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
    # reviewed_sha가 없는 상태는 읽지 않는다. 그런 PR은 회차 1부터 다시 시작한다.
    return state if isinstance(state, dict) and "reviewed_sha" in state else None


def find_previous_summary(comments: list[dict]) -> dict | None:
    """검토 봇 계정이 쓴 마지막 요약. 다른 계정이 marker를 흉내 낸 코멘트는 무시한다."""
    for comment in reversed(comments):
        login = (comment.get("user") or {}).get("login")
        if login == BOT_LOGIN and (comment.get("body") or "").startswith(MARKER):
            return comment
    return None


def next_round(state: dict | None) -> int:
    return int(state["round"]) + 1 if state else 1


def verdict_for(p0: int, p1: int, scope: str) -> str:
    if p0:
        return "차단"
    if p1:
        return "수정 필요"
    return "통과" if scope == SCOPE_FULL else NO_VERDICT


def build_review(
    result: dict, state: dict | None, head: str, pr_paths: set[str], scope: str = SCOPE_FULL, comment_id: int = 0
) -> dict:
    """봇 결과와 이전 상태로 이번 회차의 지적 목록, 판정, 게시 대상을 정한다.

    범위가 미완료면 봇 결과를 읽지 않고 회차와 검토 커밋을 이전 상태 그대로 둔다.
    """
    if scope == SCOPE_INCOMPLETE:
        result = {}
        round_no = int(state["round"]) if state else 0
        reviewed_sha = state["reviewed_sha"] if state else ""
        comment_id = int(state.get("reviewed_comment_id", 0)) if state else 0
    else:
        round_no, reviewed_sha = next_round(state), head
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
            "path": clean(path, 300),
            "line": line,
            "text": clean(item.get("text", "")),
            "status": OPEN,
            "note": "",
            "inline": path in pr_paths and line > 0,
        })
    for index, finding in enumerate([f for f in new if f["inline"]]):
        finding["inline"] = index < INLINE_LIMIT

    questions = [clean(q) for q in (result.get("questions") or []) if str(q).strip()][:NEW_LIMIT]
    intent = result.get("intent") if isinstance(result.get("intent"), dict) else {}
    if intent.get("clear") is False:
        questions.append("PR 본문과 변경이 맞지 않는다: " + clean(intent.get("summary", ""), 400))
    unexplained = sorted(pr_paths & {str(p) for p in (intent.get("unexplained_paths") or [])})
    everything = previous + new
    still_open = [f for f in everything if f["status"] == OPEN]
    p0 = sum(1 for f in still_open if f["grade"] == "P0")
    p1 = sum(1 for f in still_open if f["grade"] == "P1")
    return {
        "round": round_no,
        "reviewed_sha": reviewed_sha,
        "reviewed_comment_id": comment_id,
        "scope": scope,
        "verdict": verdict_for(p0, p1, scope),
        "p0": p0,
        "p1": p1,
        "p2": p2_count,
        "dropped": dropped,
        "previous": previous,
        "new": new,
        "questions": questions,
        "reviewed": clean(result.get("reviewed", "")),
        "not_reviewed": clean(result.get("not_reviewed", "")),
        "unexplained": [clean(p, 300) for p in unexplained],
        "escalations": merge_escalations(state, result.get("risk_escalations")),
    }


def merge_escalations(state: dict | None, new) -> list[dict]:
    """이전 회차까지 받아들인 상향과 이번 상향. 한 번 올린 파일은 PR이 끝날 때까지 내려가지 않는다."""
    merged = {}
    for item in list((state or {}).get("escalations") or []) + list(new or []):
        if isinstance(item, dict) and str(item.get("path", "")):
            merged.setdefault(str(item["path"]), item)
    return list(merged.values())


def carry_review(state: dict) -> dict:
    """건너뛴 실행의 요약. 회차, 지적, 질문을 이전 상태 그대로 다시 그린다."""
    findings = [dict(f) for f in state.get("findings", [])]
    prefix = f"R{state['round']}-"
    still_open = [f for f in findings if f["status"] == OPEN]
    scope = state.get("scope", SCOPE_INCOMPLETE)
    p0 = sum(1 for f in still_open if f["grade"] == "P0")
    p1 = sum(1 for f in still_open if f["grade"] == "P1")
    return {
        "round": int(state["round"]),
        "reviewed_sha": state["reviewed_sha"],
        "reviewed_comment_id": int(state.get("reviewed_comment_id", 0)),
        "scope": scope,
        "verdict": verdict_for(p0, p1, scope),
        "p0": p0,
        "p1": p1,
        "p2": int(state.get("p2", 0)),
        "dropped": int(state.get("dropped", 0)),
        "previous": [f for f in findings if not f["id"].startswith(prefix)],
        "new": [f for f in findings if f["id"].startswith(prefix)],
        "questions": [clean(q) for q in state.get("questions", [])],
        "reviewed": clean(state.get("reviewed", "")),
        "not_reviewed": clean(state.get("not_reviewed", "")),
        "unexplained": [clean(p, 300) for p in state.get("unexplained", [])],
        "escalations": merge_escalations(state, []),
        "shortened": state.get("shortened"),
    }


def apply_escalations(risk: dict, escalations: list[dict], pr_paths: set[str], carried: list[dict] = ()) -> dict:
    """모델이 낸 상향을 PR 파일에만 적용한다. 등급은 올라가기만 하고 내려가지 않는다.

    carried는 이전 실행이 받아들인 상향이다. 뒤 커밋이 그 파일의 이름을 바꿔 PR 파일에서 빠져도 PR 등급은 high로 남는다.
    경로는 다음 실행이 PR 파일과 대조하므로 고치지 않고 저장하고, 요약에 그릴 때 clean한다.
    """
    kept = {str(item.get("path", "")) for item in carried if isinstance(item, dict)}
    accepted = []
    for item in escalations:
        path = str(item.get("path", ""))
        if path not in pr_paths and path not in kept:
            continue
        accepted.append({"path": path, "reason": clean(item.get("reason", ""), 300)})
        for f in risk.get("files", []):
            if f["path"] == path:
                f["tier"] = pr_risk.strictest([f["tier"], "high"])
        if path not in risk.setdefault("read_files", []):
            risk["read_files"].append(path)
    if accepted:
        risk["tier"] = pr_risk.strictest([risk["tier"], "high"])
    risk["escalations"] = accepted
    return risk


def author_confirm_count(comments: list[dict], author: str) -> int:
    """작성 세션이 단 `[확인 필요]` 코멘트 수. `[해소]`로 바뀐 것은 세지 않는다."""
    return sum(
        1 for c in comments
        if (c.get("user") or {}).get("login") == author and (c.get("body") or "").lstrip().startswith(CONFIRM_HEAD)
    )


def decision_reasons(review: dict, risk: dict, confirm_count: int) -> list[str]:
    """review:needs-decision을 붙이는 사유. 하나라도 있으면 사람이 정할 것이 있다."""
    reasons = []
    if review["p0"]:
        reasons.append(f"남은 P0 {review['p0']}건")
    if review["p1"] and review["round"] >= MAX_ROUND:
        reasons.append(f"{MAX_ROUND}회차 뒤 남은 P1 {review['p1']}건")
    if review["questions"]:
        reasons.append(f"봇 질문 {len(review['questions'])}건")
    if confirm_count:
        reasons.append(f"작성 측의 확인 필요 {confirm_count}건")
    if risk.get("tier") == "review-guard":
        reasons.append("리뷰 기준·차단 장치·CI를 바꾼다. 해당 파일을 사람이 읽는다")
    if str(risk.get("reason", "")).startswith(pr_risk.UNDECIDABLE):
        reasons.append("위험 등급 " + clean(risk["reason"], 300))
    for check in risk.get("checks", []):
        if check["status"] != pr_risk.RAN:
            reasons.append(f"필수 검증 {check['task']} {check['status']}")
    if review["scope"] != SCOPE_FULL:
        reasons.append(f"범위 {review['scope']}")
    if review.get("unexplained"):
        shown = review["unexplained"][:READ_LIST_LIMIT]
        more = f" 외 {len(review['unexplained']) - len(shown)}개" if len(review["unexplained"]) > len(shown) else ""
        reasons.append(f"PR 의도와 맞지 않는 파일 {len(review['unexplained'])}개: " + ", ".join(shown) + more)
    return reasons


def labels_to_apply(tier: str, needs_decision: bool) -> set[str]:
    return {f"risk:{tier}"} | ({DECISION_LABEL} if needs_decision else set())


def label_changes(current: set[str], wanted: set[str]) -> tuple[list[str], list[str]]:
    """(더할 것, 뺄 것). 이 스크립트가 관리하지 않는 레이블은 건드리지 않는다."""
    managed = current & set(MANAGED_LABELS)
    return sorted(wanted - managed), sorted(managed - wanted)


def explanation_doc_changes(bodies: list[str], pr_paths: set[str]) -> list[str]:
    """소명이 근거로 든 문서(`.md` 경로, `ADR NNN`) 가운데 이 PR이 바꾼 것."""
    changed = set()
    for body in bodies:
        for path in re.findall(r"[\w./가-힣-]+\.md", body):
            if path in pr_paths:
                changed.add(path)
        for number in re.findall(r"ADR\s*(\d{3})", body):
            changed.update(p for p in pr_paths if p.startswith(f"docs/decisions/{number}-"))
    return sorted(changed)


def parse_history_line(line: str) -> tuple[str, str, str, str] | None:
    """결함 이력 한 줄 `- <경로 글롭> · <결함 조건> · <확인 방법> · <출처>`를 네 칸으로 나눈다."""
    if not line.startswith("- "):
        return None
    cells = [c.strip() for c in line[2:].split(" · ")]
    if len(cells) != 4 or not all(cells):
        return None
    glob = cells[0].strip("`").strip()
    if not glob:
        return None
    return glob, cells[1], cells[2], cells[3]


def select_history(text: str, paths: set[str]) -> list[str]:
    """PR 경로 하나라도 글롭이 맞는 이력 줄."""
    picked = []
    for line in text.splitlines():
        parsed = parse_history_line(line)
        if parsed and any(pr_risk.glob_match(p, parsed[0]) for p in paths):
            picked.append(line)
    return picked


def append_history(system_prompt: Path, history: Path, paths: set[str]) -> int:
    lines = select_history(history.read_text(encoding="utf-8"), paths) if history.exists() else []
    if lines:
        with system_prompt.open("a", encoding="utf-8") as handle:
            handle.write("\n\n" + HISTORY_HEADING + "\n\n" + "\n".join(lines) + "\n")
    return len(lines)


def risk_lines(review: dict) -> list[str]:
    risk = review.get("risk")
    if not risk:
        return []
    lines = ["", "**사람이 읽을 파일**"]
    read = set(risk.get("read_files", []))
    reasons = risk.get("rule_reasons", {})
    listed = []
    for rule_id, paths in (risk.get("rules") or {}).items():
        mine = [p for p in paths if p in read]
        if not mine:
            continue
        shown = ", ".join(f"`{clean(p, 300)}`" for p in mine[:READ_LIST_LIMIT])
        more = f" 외 {len(mine) - READ_LIST_LIMIT}개" if len(mine) > READ_LIST_LIMIT else ""
        listed.append(f"- {clean(reasons.get(rule_id, rule_id), 200)}({rule_id}): {shown}{more}")
    for item in risk.get("escalations", []):
        listed.append(f"- 봇 상향(high): `{clean(item['path'], 300)}` {clean(item['reason'], 300)}")
    lines += listed or ["없음"]
    lines += ["", "**필수 검증**"]
    checks = [
        f"- {c['task']}: {c['status']}" + (f" (프로파일 {clean(c['profile'], 50)})" if c["profile"] else "")
        for c in risk.get("checks", [])
    ]
    if checks:
        checks.append("실행 신고는 PR 본문의 자기 신고이고 실행 증거가 아니다.")
    lines += checks or ["없음"]
    factors = risk.get("factors") or {}
    if review["scope"] == SCOPE_OVERSIZED:
        size = f"파일 {factors.get('files', 0)}개, 바뀐 줄 {factors.get('lines', 0)}줄"
        # 규칙 파일을 읽지 못하면 risk에 크기 판정이 없다. post가 기본 기준으로 센 값을 쓴다.
        if review.get("size_exceeded", risk.get("oversized")):
            lines += ["", f"{size}로 크기 기준을 넘어 봇이 읽지 않았다."]
        else:
            lines += ["", f"{size}로 센 크기는 기준 안이지만 GitHub이 diff를 거절해 봇이 읽지 않았다."]
    if review.get("doc_changes"):
        lines += ["", "소명 근거 문서가 이 PR에서 바뀜: " + ", ".join(f"`{clean(p, 300)}`" for p in review["doc_changes"])]
    lines += ["", "**결정 필요**"]
    lines += [f"- {r}" for r in review.get("decision_reasons", [])] or ["없음"]
    if review.get("label_error"):
        lines.append("레이블을 쓰지 못했다. 레이블이 저장소에 있는지와 post job의 권한을 확인한다.")
    return lines


def finding_line(finding: dict) -> str:
    where = f"`{finding['path']}:{finding['line']}`" if finding["line"] else f"`{finding['path']}`"
    return f"- [{finding['grade']}] {finding['id']} {where} {finding['text']}"


def verdict_line(review: dict) -> str:
    explained = sum(1 for f in review["previous"] if f["status"] == EXPLAINED)
    commit = review["reviewed_sha"][:7] or "없음"
    return (
        f"판정: {review['verdict']} · 범위: {review['scope']} · 등급: {(review.get('risk') or {}).get('tier', '없음')}"
        f" · 회차 {review['round']} · 검토 커밋 {commit}"
        f" · P0 {review['p0']} · P1 {review['p1']} · P2 {review['p2']}"
        f" · 질문 {len(review['questions'])} · 소명됨 {explained}"
    )


def encode_state(review: dict) -> str:
    keys = ("id", "grade", "path", "line", "text", "status", "note", "inline")
    state = {
        "round": review["round"],
        "reviewed_sha": review["reviewed_sha"],
        "reviewed_comment_id": review["reviewed_comment_id"],
        "scope": review["scope"],
        "p2": review["p2"],
        "dropped": review["dropped"],
        "questions": review["questions"],
        "reviewed": review["reviewed"],
        "not_reviewed": review["not_reviewed"],
        "unexplained": review.get("unexplained", []),
        "shortened": review.get("shortened"),
        "risk_sha": review.get("risk_sha", ""),
        "escalations": (review.get("risk") or {}).get("escalations", []),
        "risk": {
            "tier": (review.get("risk") or {}).get("tier", ""),
            "rules": {k: len(v) for k, v in ((review.get("risk") or {}).get("rules") or {}).items()},
        },
        "findings": [{k: f.get(k) for k in keys} for f in review["previous"] + review["new"]],
    }
    encoded = json.dumps(state, ensure_ascii=False).replace("<", "\\u003c").replace(">", "\\u003e")
    return f"{STATE_OPEN} {encoded} -->"


def render_summary(review: dict) -> str:
    previous, new = review["previous"], review["new"]
    explained = [f for f in previous if f["status"] == EXPLAINED]
    counts = {s: sum(1 for f in previous if f["status"] == s) for s in STATUSES}
    lines = [MARKER, verdict_line(review), "", "이 판정은 봇의 판정이고 사람의 승인을 대신하지 않는다."]
    if review["scope"] == SCOPE_INCOMPLETE:
        lines.append("봇 결과가 없거나 형식이 맞지 않아 이번 커밋은 검토되지 않았다. 사람이 읽는다.")
    if review["round"] > MAX_ROUND and any(f["status"] == OPEN for f in previous):
        lines.append(f"회차가 {MAX_ROUND}를 넘었다. 이전 지적 가운데 남은 것은 더 왕복하지 않고 사람이 확인한다.")
    lines += risk_lines(review)
    lines += ["", "**새 지적**"]
    lines += [finding_line(f) + ("" if f.get("inline") else " (인라인 없음)") for f in new] or ["없음"]
    lines += ["", f"**이전 지적** 해결됨 {counts[RESOLVED]} · 소명됨 {counts[EXPLAINED]} · 남음 {counts[OPEN]}"]
    lines += [f"{finding_line(f)} / {f['status']}" for f in previous if f["status"] != EXPLAINED] or ["없음"]
    lines += ["", "**소명됨**"]
    lines += [f"{finding_line(f)} / 소명: {f['note']}" for f in explained] or ["없음"]
    lines += ["", "**질문**"]
    lines += [f"- {q}" for q in review["questions"]] or ["없음"]
    lines += ["", f"본 범위: {review['reviewed'] or '적지 않음'}", f"못 본 범위: {review['not_reviewed'] or '적지 않음'}"]
    if review["p2"]:
        lines.append(f"P2 {review['p2']}건은 게시하지 않았다.")
    if review["dropped"]:
        lines.append(f"새 지적이 {NEW_LIMIT}건을 넘어 {review['dropped']}건은 게시하지 않았다.")
    if review.get("shortened") is not None:
        lines.append(f"요약이 코멘트 길이 상한을 넘어 지적·질문·범위 글을 {review['shortened']}자로 줄였다.")
    lines += ["", encode_state(review)]
    return "\n".join(lines) + "\n"


def shorten(review: dict, limit: int) -> dict:
    def cut(text: str) -> str:
        return text[:limit]

    def cut_finding(f: dict) -> dict:
        return dict(f, text=cut(f.get("text", "")), note=cut(f.get("note", "")))

    return dict(
        review,
        previous=[cut_finding(f) for f in review["previous"]],
        new=[cut_finding(f) for f in review["new"]],
        questions=[cut(q) for q in review["questions"]],
        reviewed=cut(review["reviewed"]),
        not_reviewed=cut(review["not_reviewed"]),
        shortened=limit,
    )


def fit_summary(review: dict) -> str:
    """요약이 코멘트 상한을 넘으면 글을 단계적으로 줄인다. 지적 번호, 등급, 경로, 상태는 줄이지 않는다."""
    body = render_summary(review)
    for limit in SHORTEN_STEPS:
        if len(body) <= SUMMARY_LIMIT:
            break
        body = render_summary(shorten(review, limit))
    return body


def gh(*args: str, stdin: str | None = None, check: bool = True) -> str:
    done = subprocess.run(["gh", "api", *args], input=stdin, capture_output=True, text=True)
    if check and done.returncode != 0:
        raise RuntimeError(f"gh api {args[0]} 실패: {done.stderr.strip()}")
    return done.stdout if done.returncode == 0 else ""


def json_lines(out: str) -> list[dict]:
    return [json.loads(line) for line in out.splitlines() if line.strip()]


def issue_comments(repo: str, pr: int) -> list[dict]:
    return json_lines(gh(f"repos/{repo}/issues/{pr}/comments", "--paginate", "--jq", ".[] | @json"))


def pr_files(repo: str, pr: int) -> list[dict]:
    return json_lines(gh(f"repos/{repo}/pulls/{pr}/files", "--paginate", "--jq", ".[] | @json"))


def file_paths(files: list[dict]) -> set[str]:
    """이름을 바꾼 파일은 옛 경로와 새 경로가 모두 든다."""
    paths = {f["filename"] for f in files}
    paths.update(f["previous_filename"] for f in files if f.get("previous_filename"))
    return paths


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


def author_comment_ids(comments: list[dict], author: str) -> list[int]:
    return [int(c["id"]) for c in comments if (c.get("user") or {}).get("login") == author]


def has_new_reply(state: dict | None, comments: list[dict], author: str) -> bool:
    """마지막으로 검토를 마친 회차가 읽은 코멘트 뒤에 작성자 코멘트가 있으면 참이다. 시각이 아니라 ID로 본다."""
    seen = int((state or {}).get("reviewed_comment_id", 0))
    return any(i > seen for i in author_comment_ids(comments, author))


def should_skip(state: dict | None, head: str, comments: list[dict], author: str) -> bool:
    if not state or state.get("scope") == SCOPE_INCOMPLETE:
        return False
    return state["reviewed_sha"] == head and not has_new_reply(state, comments, author)


def use_since_diff(state: dict | None) -> bool:
    """직전 회차가 전체를 보지 못했으면 이전 커밋 뒤의 diff가 아니라 전체 diff를 본다."""
    return bool(state and state.get("reviewed_sha") and state.get("scope") == SCOPE_FULL)


def collect(
    repo: str, pr: int, head: str, out: Path, rules_path: Path = pr_risk.DEFAULT_RULES,
    history: Path | None = None, system_prompt: Path | None = None,
) -> int:
    info = json.loads(gh(f"repos/{repo}/pulls/{pr}"))
    if is_stale(info, head):
        set_output("skip", "true")
        print("이 실행의 커밋이 PR의 현재 head가 아니다. 옛 커밋은 검토하지 않는다.")
        return 0
    author = info["user"]["login"]
    comments = issue_comments(repo, pr)
    summary = find_previous_summary(comments)
    state = parse_state(summary["body"]) if summary else None
    set_output("reviewed_comment_id", str(max(author_comment_ids(comments, author), default=0)))
    if should_skip(state, head, comments, author):
        set_output("skip", "true")
        print("이전 회차가 이 커밋을 이미 검토했고 그 뒤 작성자 코멘트가 없다. 건너뛴다.")
        return 0
    set_output("skip", "false")
    files = pr_files(repo, pr)
    if pr_risk.is_oversized(files, read_rules(rules_path) or {}):
        # GitHub diff API는 파일 300개·2만 줄을 넘으면 거절한다. 모델을 돌리지 않는다.
        set_output("oversized", "true")
        print(f"파일 {len(files)}개로 크기 기준을 넘었다. 모델 검토를 하지 않는다.")
        return 0
    try:
        full = pr_diff(repo, pr)
    except RuntimeError as exc:
        if not DIFF_TOO_LARGE.search(str(exc)):
            raise
        # 바뀐 줄 수로 센 크기는 기준 안이지만 GitHub이 diff를 거절했다. 크기 초과와 같게 다룬다.
        set_output("oversized", "true")
        print(f"GitHub이 diff를 거절했다. 모델 검토를 하지 않는다: {exc}")
        return 0
    set_output("oversized", "false")
    if history and system_prompt:
        print(f"결함 이력 {append_history(system_prompt, history, file_paths(files))}줄을 붙였다.")

    # PR이 같은 이름의 디렉터리를 커밋해 두었을 수 있다. 입력은 이 스크립트가 쓴 것만 남긴다.
    shutil.rmtree(out, ignore_errors=True)
    out.mkdir(parents=True)
    (out / "pr.md").write_text(
        f"작성자: {author}\n회차: {next_round(state)}\n제목: {info.get('title', '')}\n\n{info.get('body') or ''}\n",
        encoding="utf-8",
    )
    mine = [c for c in comments if (c.get("user") or {}).get("login") == author]
    (out / "author-comments.md").write_text(
        "\n\n".join(f"## {c['created_at']}\n\n{c.get('body') or ''}" for c in mine) or "없음\n", encoding="utf-8"
    )
    carried = [f for f in (state or {}).get("findings", []) if f.get("status") != RESOLVED]
    (out / "previous.json").write_text(json.dumps(carried, ensure_ascii=False, indent=2), encoding="utf-8")
    (out / "diff.patch").write_text(full, encoding="utf-8")
    if use_since_diff(state):
        since = gh(
            f"repos/{repo}/compare/{state['reviewed_sha']}...{head}",
            "-H", "Accept: application/vnd.github.diff", check=False,
        )
        since = filter_patch(since, patch_paths(full))
        if since:
            (out / "diff-since-last.patch").write_text(since, encoding="utf-8")
    return 0


def read_rules(path: Path) -> dict | None:
    """규칙 파일을 읽지 못하면 None. 호출부가 등급을 판정 불가(high)로 둔다."""
    try:
        return pr_risk.load_rules(path)
    except (OSError, ValueError) as exc:
        print(f"규칙 파일을 읽지 못했다: {path}: {exc}", file=sys.stderr)
        return None


def merge_base(repo: str, base: str, head: str) -> str | None:
    out = gh(f"repos/{repo}/compare/{base}...{head}", "--jq", ".merge_base_commit.sha", check=False).strip()
    return out or None


def content_reader(repo: str, base: str | None, head: str):
    """pr_risk가 YAML 키를 풀 때 읽는 파일 내용. 읽지 못하면 None이고 파일 단위로 판정된다."""
    def read(side: str, path: str) -> str | None:
        ref = base if side == "base" else head
        if not ref:
            return None
        out = gh(
            f"repos/{repo}/contents/{quote(path)}?ref={ref}", "-H", "Accept: application/vnd.github.raw", check=False
        )
        return out or None
    return read


def write_labels(repo: str, pr: int, current: set[str], wanted: set[str]) -> bool:
    add, remove = label_changes(current, wanted)
    ok = True
    if add:
        payload = json.dumps({"labels": add})
        ok = bool(gh(f"repos/{repo}/issues/{pr}/labels", "-X", "POST", "--input", "-", stdin=payload, check=False))
    for name in remove:
        ok = bool(gh(f"repos/{repo}/issues/{pr}/labels/{quote(name, safe='')}", "-X", "DELETE", check=False)) and ok
    return ok


def post(repo: str, pr: int, head: str, rules_path: Path = pr_risk.DEFAULT_RULES) -> int:
    current = json.loads(gh(f"repos/{repo}/pulls/{pr}"))
    if is_stale(current, head):
        print("이 실행의 커밋이 PR의 현재 head가 아니다. 아무것도 쓰지 않는다.")
        return 0
    author = (current.get("user") or {}).get("login", "")
    rules = read_rules(rules_path)
    files = pr_files(repo, pr)
    pr_paths = file_paths(files)
    comments = issue_comments(repo, pr)
    summary = find_previous_summary(comments)
    state = parse_state(summary["body"]) if summary else None
    size_exceeded = pr_risk.is_oversized(files, rules or {})
    oversized = os.environ.get("PR_REVIEW_OVERSIZED") == "true" or size_exceeded
    result = None if oversized else validate_result(os.environ.get("PR_REVIEW_RESULT", ""))
    skipped = os.environ.get("PR_REVIEW_SKIP") == "true"
    # collect가 건너뛰기 전에 실패하거나 취소된 실행도, 건너뛸 조건이면 이전 검토를 그대로 다시 그린다.
    # 그 뒤 작성자 코멘트가 있으면 판정받지 않은 소명이 있으므로 미완료다.
    unreviewed_rerun = result is None and should_skip(state, head, comments, author)
    fresh = not ((skipped or unreviewed_rerun) and state)
    if not fresh:
        review = carry_review(state)
    else:
        scope = SCOPE_OVERSIZED if oversized else SCOPE_FULL if result is not None else SCOPE_INCOMPLETE
        comment_id = int(os.environ.get("PR_REVIEW_COMMENT_ID") or 0)
        review = build_review(result or {}, state, head, pr_paths, scope, comment_id)

    if rules is None:
        risk = pr_risk.undecidable(f"규칙 파일을 읽지 못했다({rules_path})")
    else:
        # 파일 API의 patch는 merge base 기준이다. 삭제 줄의 키 경로는 merge base의 파일에서 푼다.
        base = merge_base(repo, (current.get("base") or {}).get("sha", ""), head)
        risk = pr_risk.assess(files, rules, current.get("body") or "", content_reader(repo, base, head))
    risk = apply_escalations(risk, review.get("escalations", []), pr_paths, (state or {}).get("escalations") or [])
    review_comments = json_lines(gh(f"repos/{repo}/pulls/{pr}/comments", "--paginate", "--jq", ".[] | @json"))
    review["risk"], review["risk_sha"], review["size_exceeded"] = risk, head, size_exceeded
    review["doc_changes"] = explanation_doc_changes(
        [c.get("body") or "" for c in comments if (c.get("user") or {}).get("login") == author], pr_paths
    )
    review["decision_reasons"] = decision_reasons(
        review, risk, author_confirm_count(comments + review_comments, author)
    )

    for finding in review["new"] if fresh and review["scope"] == SCOPE_FULL else []:
        if not finding["inline"]:
            continue
        body = f"[{finding['grade']}] {finding['id']} {finding['text']}"
        payload = json.dumps(
            {"body": body, "commit_id": head, "path": finding["path"], "line": finding["line"], "side": "RIGHT"}
        )
        if not gh(f"repos/{repo}/pulls/{pr}/comments", "-X", "POST", "--input", "-", stdin=payload, check=False):
            finding["inline"] = False

    labels = {lab["name"] for lab in current.get("labels") or []}
    wanted = labels_to_apply(risk["tier"], bool(review["decision_reasons"]))
    review["label_error"] = not write_labels(repo, pr, labels, wanted)

    payload = json.dumps({"body": fit_summary(review)})
    if summary:
        gh(f"repos/{repo}/issues/comments/{summary['id']}", "-X", "PATCH", "--input", "-", stdin=payload)
    else:
        gh(f"repos/{repo}/issues/{pr}/comments", "-X", "POST", "--input", "-", stdin=payload)
    print(f"판정 {review['verdict']}, 범위 {review['scope']}, 등급 {risk['tier']}, 회차 {review['round']}")
    return 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("command", choices=("collect", "post"))
    parser.add_argument("--repo", required=True)
    parser.add_argument("--pr", required=True, type=int)
    parser.add_argument("--head", required=True)
    parser.add_argument("--out", type=Path)
    parser.add_argument("--rules", type=Path, default=pr_risk.DEFAULT_RULES)
    parser.add_argument("--defect-history", type=Path)
    parser.add_argument("--system-prompt", type=Path)
    args = parser.parse_args(argv)
    if args.command == "collect":
        if not args.out:
            parser.error("collect에는 --out이 필요하다")
        return collect(args.repo, args.pr, args.head, args.out, args.rules, args.defect_history, args.system_prompt)
    return post(args.repo, args.pr, args.head, args.rules)

if __name__ == "__main__":
    sys.exit(main())
