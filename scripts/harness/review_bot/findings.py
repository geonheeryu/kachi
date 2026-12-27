"""확인 결과로 게시할 지적을 고르고 이전 지적의 상태를 고쳐 판정을 정한다. 바뀌면 사람이 직접 읽을 보호 경로의 목록도 갖는다."""

from __future__ import annotations

import re
from collections import Counter
from collections.abc import Mapping, Set
from itertools import zip_longest

from check_docs import glob_to_regex
from review_bot.patch import location, written_path
from review_bot.results import (
    EXPLAINED, GRADES, KEEP, NEW_LIMIT, NO_SUMMARY, OPEN, RESOLVED, REVIEWERS, STATUSES, UNFOUNDED, new_candidates,
)
from review_bot.stage1 import NOT_COMPARED, stage1_result
from review_bot.state import next_round
from review_bot.text import field_text, plain, shorten

NO_VERDICT = "판정 없음"
UNCONFIRMED = "확인 안 됨"  # 답이 없는 후보에 붙이는 표시
INLINE_LIMIT = 10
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
RULE_LIMIT = 200
KIND_LIMIT = 40
PRE_EXISTING_LIMIT = 5
# 리뷰 기준과 차단 장치의 glob. 문법은 check_docs.glob_to_regex를 따른다
PROTECTED_PATHS = (
    ".github/workflows/pr-review.yml",
    ".github/workflows/pr-risk.yml",
    ".github/workflows/merge-policy.yml",
    ".github/workflows/merge-check.yml",
    ".github/workflows/ci.yml",
    "harness.json",
    ".agents/pr-review-common.md",
    ".agents/pr-review-confirm.md",
    ".agents/pr-review-security.md",
    ".agents/pr-risk-rules.json",
    ".agents/merge-policy.json",
    ".agents/code-review-guideline.md",
    ".agents/skills/pr-review/SKILL.md",
    ".claude/agents/pr-guideline-reviewer.md",
    ".claude/agents/pr-defect-reviewer.md",
    ".claude/settings.json",
    "scripts/harness/pr_review.py",
    "scripts/harness/github_api.py",
    "scripts/harness/review_bot/**",
    "scripts/harness/pr_risk.py",
    "scripts/harness/wording_only.py",
    "scripts/harness/merge_policy.py",
    "scripts/harness/merge_report.py",
    "scripts/harness/merge_pulls.py",
    "scripts/harness/merge_check.py",
    "scripts/harness/check_docs.py",
    "scripts/harness/_utils.py",
    "scripts/harness/hooks/pre_tool_use.py",
    "scripts/harness/githooks/**",
    "**/REVIEW.md",
)
PROTECTED_PATTERNS = {glob: glob_to_regex(glob) for glob in PROTECTED_PATHS}


def protecting_glob(path: str) -> str | None:
    """PROTECTED_PATHS에서 path에 맞는 첫 glob. 보호 파일이 아니면 None이다."""
    # glob을 옮긴 정규식의 `.`은 줄바꿈에 맞지 않는다. 줄바꿈이 든 디렉터리의 파일도 맞도록 빈칸으로 바꿔 댄다.
    name = " ".join(path.splitlines())
    return next((glob for glob, pattern in PROTECTED_PATTERNS.items() if pattern.match(name)), None)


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
    heaviest_last = sorted(found["previous"], key=lambda answer: STATUSES.index(answer["status"]))
    return {answer["id"]: answer for answer in heaviest_last}


def accepts(finding: dict, status: str | None, head: str, explanations: str) -> bool:
    """이전 지적에 봇이 답한 상태를 받는가. 답이 빠졌으면 status가 None이다. 받지 않은 답은 빠진 답과 똑같이 앞 상태로 본다."""
    if status == RESOLVED:
        # 남음이라고 답한 커밋에서 코드가 바뀌지 않았으면 해결될 수 없다
        return finding["open_at"] != head
    if status == EXPLAINED and finding["status"] != EXPLAINED:
        # \b는 한글을 낱말 글자로 보아 "R1-1은"에서 번호를 찾지 못한다
        return bool(re.search(rf"(?<![A-Za-z0-9-]){re.escape(finding['id'])}(?![0-9])", explanations))
    return status is not None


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


def select_pre_existing(items: list[dict], listed: list[dict], since_paths: Set[str], pr_paths: Set[str]) -> tuple[list[dict], int]:
    """요약에 새로 적을 원래 있던 결함과 적지 못한 건수.

    앞 회차에 적은 위치(listed의 경로와 줄)는 다시 적지 않는다. 이전 회차 뒤에 바뀐 파일(since_paths)이 있으면 그 파일의 것만 적는다.
    since_paths가 비어 있으면 봇이 diff-since-last.patch 없이 전체를 보았으므로 모두 받는다.
    상한은 앞 회차 것을 합쳐 센다.
    """
    known = {(f["path"], f["line"]) for f in listed}
    kept = []
    for item in items:
        path, line = written_path(item["path"], pr_paths), item["line"]
        if not path or line <= 0 or (path, line) in known:
            continue
        if since_paths and item["path"] not in since_paths:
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


def decide_candidates(
    listed: list[dict], confirm: dict | None, round_no: int, head: str, pr_paths: Set[str],
) -> tuple[list[dict], list[dict], list[dict]]:
    """새 후보를 게시할 지적, 확인이 게시에서 뺀 P1, 다른 후보에 묶인 후보로 나눈다.

    confirm은 확인 결과다. 확인을 기대하지 않은 실행은 None이고 묶거나 빼는 후보가 없다.
    """
    def place_and_title(item: dict) -> dict:
        return {"path": written_path(item["path"], pr_paths), "line": item["line"], "title": field_text(item, "title", TITLE_LIMIT)}

    new, rejected, merged = [], [], []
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
        mark, note = marks[item["id"]]
        new.append({
            "id": number,
            "grade": item["grade"],
            **place_and_title(item),
            # 인라인 코멘트의 위치로 보낼 경로. path는 다듬은 글일 수 있어 실제 경로와 다를 수 있다.
            "diff_path": item["path"],
            "when": field_text(item, "when", WHEN_LIMIT),
            "why": with_places(field_text(item, "why", WHY_LIMIT), [location(other["path"], other["line"]) for other in others]),
            "rule": plain(item["rule"], RULE_LIMIT),
            "kind": plain(item["kind"], KIND_LIMIT),
            "by": [name for name in REVIEWERS if any(name in member["by"] for member in group)],
            "status": OPEN,
            # 봇이 마지막으로 남음이라고 답한 실행의 head
            "open_at": head,
            "note": "",
            "confirm_mark": mark,
            "confirm_note": note,
            # 인라인 코멘트의 주소. post_inlines가 단 뒤에 채운다.
            "url": "",
            "inline": item["path"] in pr_paths and item["line"] > 0,
        })
    return new, rejected, merged


def build_review(
    results: Mapping[str, dict],
    state: dict | None,
    head: str,
    pr_paths: Set[str],
    *,
    seen: int = 0,
    since_paths: Set[str] = frozenset(),
    usage: Mapping[str, dict] | None = None,
    omitted: list[str] | None = (),
    stage1: dict | None = None,
    incomplete: str = "",
    version: str = NO_SUMMARY,
    explanations: str = "",
) -> dict:
    """단계마다의 결과와 이전 상태로 이번 회차의 지적 목록, 판정, 게시 대상을 정한다.

    results는 read_results의 것이다. seen은 봇이 읽은 작성자 코멘트의 최대 ID, since_paths는 이전 회차 뒤에 바뀐 파일, usage는 단계마다의 측정 값이다.
    omitted는 봇이 받지 못한 하위 REVIEW.md의 경로이고, 그 목록을 읽지 못했으면 None이다.
    stage1은 compare_stage1의 결과다. 주지 않으면 대조하지 않은 것으로 적는다.
    incomplete는 기대한 리뷰어 하나가 결과를 내지 못한 까닭이다. 있으면 판정을 내지 않고 검토 커밋과 seen은 앞 회차의 것으로 둔다.
    version은 이 결과로 만들 요약의 판, explanations는 seen까지의 작성자 코멘트를 이은 글이다.
    """
    reviews = {name: results[name] for name in REVIEWERS if name in results}
    confirm = results.get("confirm")
    before = {"sha": "", "seen": 0, "findings": [], "pre_existing": [], "rejected": [], **(state or {})}
    round_no = next_round(state)
    previous = [dict(f) for f in before["findings"]]
    answers = {name: read_answers(found) for name, found in reviews.items()}
    for finding in previous:
        update_previous(finding, answers, head, explanations)

    listed, candidate_counts = new_candidates(reviews)
    dropped = candidate_counts.total() - len(listed)
    new, rejected, merged = decide_candidates(listed, confirm, round_no, head, pr_paths)
    for index, finding in enumerate([f for f in new if f["inline"]]):
        finding["inline"] = index < INLINE_LIMIT

    p0, p1 = open_counts(previous + new)
    # NEW_LIMIT을 넘은 후보는 아무도 확인하지 않았다. 앞의 후보가 모두 기각되어도 통과로 보지 않는다
    verdict = NO_VERDICT if incomplete else "차단" if p0 else "수정 필요" if p1 or dropped else "통과"
    confirm_ran = confirm is not None and bool(listed)
    unverified = [
        [text for item in found["unverified"] if (text := shorten(plain(item), UNVERIFIED_LIMIT))] for found in reviews.values()
    ]
    # 상한에서 한 리뷰어의 질문이 다른 리뷰어의 것을 모두 밀어내지 않게 번갈아 놓는다
    questions = [q for pair in zip_longest(*(found["questions"] for found in reviews.values())) for q in pair if q]
    pre_existing, pre_existing_dropped = select_pre_existing(
        [item for found in reviews.values() for item in found["pre_existing"]], before["pre_existing"], since_paths, pr_paths,
    )
    return {
        "round": round_no,
        "version": version,
        "head": head,
        "sha": before["sha"] if incomplete else head,
        "seen": before["seen"] if incomplete else seen,
        "verdict": verdict,
        "incomplete": incomplete,
        "p0": p0,
        "p1": p1,
        "p2": sum(f["grade"] == "P2" for found in reviews.values() for f in found["findings"]),
        "dropped": dropped,
        "previous": previous,
        "resolved": resolved_count(previous) - resolved_count(before["findings"]),
        "new": new,
        "counts": {
            name: {
                "candidates": candidate_counts[name],
                "rejected": sum(name in item["by"] for item in rejected),
                "published": sum(name in finding["by"] for finding in new),
            }
            for name in reviews
        },
        "rejected": rejected,
        "rejected_listed": before["rejected"],
        "merged": merged,
        "pre_existing": pre_existing,
        "pre_existing_dropped": pre_existing_dropped,
        "pre_existing_listed": before["pre_existing"],
        "usage": {name: values for name, values in (usage or {}).items() if name != "confirm" or confirm_ran},
        "questions": [
            {"ask": field_text(q, "ask", ASK_LIMIT), "why": field_text(q, "why", ASK_WHY_LIMIT)} for q in questions[:NEW_LIMIT]
        ],
        "protected": sorted(path for path in pr_paths if protecting_glob(path)),
        "omitted": omitted,
        "stage1": stage1 or stage1_result(failed=NOT_COMPARED),
        "reviewed": {name: text for name, found in reviews.items() if (text := plain(found["reviewed"]))},
        "unverified": [text for texts in unverified for text in texts[:UNVERIFIED_ITEMS]],
        "unverified_dropped": sum(len(texts[UNVERIFIED_ITEMS:]) for texts in unverified),
    }
