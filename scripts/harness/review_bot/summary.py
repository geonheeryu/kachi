"""요약과 인라인 코멘트의 글을 만들어 PR에 쓴다. 요약이 코멘트 상한을 넘으면 정한 순서로 줄인다."""

from __future__ import annotations

import json
import re
import sys
from collections.abc import Mapping
from dataclasses import dataclass

import github_api
from review_bot.findings import (
    NOTE_LIMIT, NO_VERDICT, PRE_EXISTING_LIMIT, PROTECTED_PATHS, UNVERIFIED_ITEMS, build_review, open_counts, protecting_glob,
)
from review_bot.patch import location
from review_bot.prompt import DIRECTORY_REVIEW_LIMIT
from review_bot.results import EXPLAINED, GRADES, NEW_LIMIT, OPEN, RESOLVED, REVIEWERS, STAGE_LABELS
from review_bot.stage1 import NOT_COMPARED, written_by
from review_bot.state import MARKER, STATE_OPEN, has_stage1_gap, hidden_state, parse_state, summary_version
from review_bot.text import TEXT_LIMIT, log_line, markdown, plain, shorten

# 인라인 코멘트의 끝에 적는 키. 봇의 글은 <를 문자 참조로 적어 이 줄을 만들지 못한다
INLINE_KEY = re.compile(r"<!-- pr-review-finding ([0-9a-f]{16}-R[0-9]+-[0-9]+) -->\s*\Z")
COMMENT_LIMIT = 65536  # GitHub 코멘트 본문의 글자 수 상한
REJECTED_LIMIT = 20  # 숨은 상태에 남기는 게시하지 않은 P1의 건수
PROTECTED_LIMIT = 2500  # 직접 읽을 파일 가운데 glob 하나에 맞는 파일의 목록
SECURITY = "보안"  # 지침 "결과" 절의 kind 값
UNREVIEWED_LIMIT = 20


def usage_line(stage_name: str, usage: dict) -> str:
    return (
        f"- {STAGE_LABELS[stage_name]}: 모델 {usage['model']} · 턴 {usage['turns']}/{usage['max_turns']}"
        f" · 종료 {usage['subtype']} · 비용 ${usage['cost']}"
    )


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
    Cut(record=True),
    Cut(record=True, without=NO_CAUSE),
    Cut(record=True, without=TITLE_ONLY),
    Cut(record=True, without=TITLE_ONLY, shown=100),
    Cut(record=True, without=TITLE_ONLY, shown=30),
    Cut(record=True, without=TITLE_ONLY, shown=30, kept=300),
    Cut(record=True, without=TITLE_ONLY, shown=30, kept=100),
    Cut(record=True, without=TITLE_ONLY, shown=30, kept=30),
    Cut(record=True, without=TITLE_ONLY, shown=30, kept=30, places=True),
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


def render_incomplete(previous: str | None, info: dict, head: str, usage: Mapping[str, dict]) -> str:
    """봇 결과가 하나도 없는 실행의 요약. usage는 기대한 단계마다의 측정 값이다. 확인 호출은 돌지 않아 적지 않는다.

    앞 회차의 지적, 검토 커밋, seen, stage1, 판은 숨은 상태에 그대로 두고 보이는 글은 접는다.
    판을 새로 매기면 실패한 job만 다시 돌려 얻은 결과가 다른 결과에 밀린 것으로 보여 게시되지 않는다.
    """
    measured = {name: values for name, values in usage.items() if name in REVIEWERS}
    state = parse_state(previous) if previous else None
    result = shown_result(previous, state) if state and state["round"] else ""
    state = state or {
        "round": 0, "version": summary_version(previous), "sha": "", "verdict": NO_VERDICT, "seen": 0, "findings": [], "pre_existing": [], "usage": measured,
        "counts": {}, "rejected": [], "stage1": {"unreviewed": [], "failed": NOT_COMPARED},
    }
    reason = no_result_reason("봇이", info, usage["bug"])

    left = [finding_head(f) for f in state["findings"] if f["status"] == OPEN]
    only_places = f"요약이 GitHub 코멘트 상한({COMMENT_LIMIT:,}자)을 넘어 남은 지적의 위치만 적"
    state_cut = f"{only_places}고 숨은 상태의 글을 줄였다."
    # 접어 둘 글의 줄과 숨은 상태를 줄이는 정도. 앞에서부터 해 보고 상한에 드는 첫 번째를 쓴다
    steps = [
        ([result], Cut()),
        ([f"{only_places}는다.", "", *left], Cut()),
        ([state_cut, "", *left], Cut(kept=300)),
        ([state_cut, "", *left], Cut(kept=100)),
        ([state_cut, "", *left], Cut(kept=30)),
        ([state_cut + (EMPTIED if state["rejected"] else ""), "", *left], Cut(places=True)),
    ]
    for shown, cut in steps:
        kept = {
            **state,
            "findings": [kept_finding(f, cut) for f in state["findings"]],
            "rejected": kept_rejected(state["rejected"], cut),
            "incomplete": {"sha": head, "reason": reason},
        }
        body = "\n".join([
            MARKER,
            INCOMPLETE_HEAD,
            unfinished_line(head, reason),
            *folded("검토 기록", "\n".join(usage_line(name, values) for name, values in measured.items())),
            *(folded(result_title(state), "\n".join(shown)) if state["round"] else []),
            "",
            hidden_state(kept),
        ]) + "\n"
        if len(body) <= COMMENT_LIMIT:
            break
    return body


def inline_url(comment: object) -> str:
    """GitHub이 준 인라인 코멘트의 주소. 읽지 못하면 비어 있고 요약에 링크를 적지 않는다."""
    url = comment.get("html_url") if isinstance(comment, dict) else None
    return url if isinstance(url, str) and re.fullmatch(r"https://[^\s<>()]+", url) else ""


def posted_inlines(repo: str, pr: int) -> dict[str, str]:
    """검토 봇 계정이 단 인라인 코멘트의 키와 주소."""
    comments = github_api.json_lines(github_api.gh(f"repos/{repo}/pulls/{pr}/comments", "--paginate", "--jq", ".[] | @json"))
    return {match[1]: inline_url(c) for c in written_by(comments, github_api.BOT_LOGIN) if (match := INLINE_KEY.search(c.get("body") or ""))}


def unpublished_lines(results: Mapping[str, dict], head: str) -> list[str]:
    """게시하지 못한 새 P0·P1을 로그에 적을 줄. diff를 요청하지 않으므로 봇이 낸 경로를 diff의 경로로 본다."""
    paths = {f["path"] for name in REVIEWERS if name in results for f in results[name]["findings"]}
    review = build_review(results, None, head, paths)
    # 묶인 후보도 적는다. 다른 결함을 잘못 묶었으면 이 로그에만 남는다
    found = sorted(review["new"] + review["merged"], key=lambda f: GRADES.index(f["grade"]))
    lines = [f"- [{f['grade']}] {location(f['path'], f['line'])} {f['title']}" for f in found]
    if review["dropped"]:
        lines.append(dropped_line(review["dropped"]))
    return [log_line(line) for line in lines]


def post_inlines(repo: str, pr: int, head: str, version: str, findings: list[dict]) -> None:
    """인라인 대상인 지적마다 코멘트를 달고 그 주소를 url에 적는다. 같은 판의 앞 시도가 단 코멘트는 다시 달지 않는다."""
    posted = posted_inlines(repo, pr)
    for finding in findings:
        if not finding["inline"]:
            continue
        key = f"{version}-{finding['id']}"
        if key in posted:
            finding["url"] = posted[key]
            continue
        payload = json.dumps(
            {"body": inline_body(finding, key), "commit_id": head, "path": finding["diff_path"], "line": finding["line"], "side": "RIGHT"}
        )
        try:
            finding["url"] = inline_url(json.loads(github_api.gh(f"repos/{repo}/pulls/{pr}/comments", "-X", "POST", "--input", "-", stdin=payload)))
        except RuntimeError as exc:
            print(f"{finding['id']}의 인라인 코멘트를 달지 못했다: {log_line(plain(str(exc), NOTE_LIMIT))}", file=sys.stderr)
        except ValueError:
            pass  # 응답이 JSON이 아니어도 코멘트는 달렸다. 링크 없이 요약을 쓴다


def write_summary(repo: str, pr: int, summary: dict | None, body: str) -> None:
    payload = json.dumps({"body": body})
    if summary:
        github_api.gh(f"repos/{repo}/issues/comments/{summary['id']}", "-X", "PATCH", "--input", "-", stdin=payload)
    else:
        github_api.gh(f"repos/{repo}/issues/{pr}/comments", "-X", "POST", "--input", "-", stdin=payload)
