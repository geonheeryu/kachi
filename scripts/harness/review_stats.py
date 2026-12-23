#!/usr/bin/env python3
"""병합된 PR의 봇 요약을 읽어 게시된 P0·P1의 반영률을 낸다. 읽기만 하고 아무 곳에도 쓰지 않는다.

반영률은 해결됨에서 "고쳤으나 결함 아님"을 뺀 수를 게시한 수로 나눈 값이다.
"고쳤으나 결함 아님"과 소명 사유(틀림, 의도, 무관)는 PR 작성자의 일반 코멘트에서 `<지적 번호>: <값>`으로 시작하는 줄로 읽는다.
형식은 .agents/skills/pr-review/SKILL.md의 "소명 사유" 절과 "pr <번호>" 절의 소명 단계에 있다. 형식에 맞는 줄이 없는 소명은 `사유 없음`이다.

세지 않는 PR은 까닭마다 건수를 따로 적는다.
  실험                base나 head 브랜치가 exp/로 시작한다
  상태를 읽지 못함    봇 요약이 없거나 숨은 상태가 review_bot/state.py가 읽는 모양이 아니다
  미완료              PR의 마지막 head의 검토를 마치지 못했다. 지적의 상태가 앞 회차의 것이다
  요청 실패           코멘트를 받지 못했다. 번호와 까닭을 로그에 적고 1로 끝난다

Usage: python3 scripts/harness/review_stats.py --repo O/R --since YYYY-MM-DD
exit 0 완료, 1 PR 목록을 받지 못했거나(합계를 내지 않는다) 읽지 못한 PR이 있다(나머지의 합계를 낸다), 2 인자가 틀렸다
"""
from __future__ import annotations

import argparse
import json
import re
import sys
from collections import Counter
from datetime import date

import github_api
from review_bot.results import EXPLAINED, OPEN, RESOLVED
from review_bot.stage1 import author_comments
from review_bot.state import find_previous_summary, parse_state, shows_verdict

SKIPPED = EXPERIMENT, UNREADABLE, INCOMPLETE, FAILED = "실험", "상태를 읽지 못함", "미완료", "요청 실패"
NOT_DEFECT = "고쳤으나 결함 아님"
NO_REASON = "사유 없음"
REASONS = ("의도", "틀림", "무관", NO_REASON)
ANSWER = re.compile(rf"^(R[0-9]+-[0-9]+): (틀림|의도|무관|{NOT_DEFECT})(?=\.|\s*$)", re.M)


def merged_pulls(repo: str, since: date) -> list[dict]:
    """since(UTC)부터 병합된 PR."""
    out = github_api.gh(f"repos/{repo}/pulls?state=closed&per_page=100", "--paginate", "--jq", ".[] | @json")
    pulls = [json.loads(line) for line in out.split("\n") if line.strip()]
    return [pull for pull in pulls if pull["merged_at"] and pull["merged_at"][:10] >= since.isoformat()]


def count_findings(findings: list[dict], explanations: str) -> Counter:
    """(등급, 상태)와 (등급, 사유)마다의 건수."""
    answers = ANSWER.findall(explanations)
    not_defects = {number for number, value in answers if value == NOT_DEFECT}
    reasons = {number: value for number, value in answers if value != NOT_DEFECT}
    counts = Counter()
    for finding in findings:
        number, grade, status = finding["id"], finding["grade"], finding["status"]
        counts[grade, status] += 1
        if status == RESOLVED and number in not_defects:
            counts[grade, NOT_DEFECT] += 1
        if status == EXPLAINED:
            counts[grade, reasons.get(number, NO_REASON)] += 1
    return counts


def read_pull(repo: str, pull: dict) -> tuple[str, Counter]:
    """세지 않는 까닭과 건수. 세는 PR이면 까닭이 빈 문자열이다."""
    if any(pull[side]["ref"].startswith("exp/") for side in ("base", "head")):
        return EXPERIMENT, Counter()
    comments = github_api.issue_comments(repo, pull["number"])
    summary = find_previous_summary(comments)
    state = parse_state(summary["body"]) if summary else None
    if state is None:
        return UNREADABLE, Counter()
    if not shows_verdict(state, pull["head"]["sha"]):
        return INCOMPLETE, Counter()
    written = author_comments(comments, pull["user"]["login"])
    return "", count_findings(state["findings"], "\n".join(c["body"] for c in written))


def grade_line(grade: str, counts: Counter) -> str:
    def part(name: str, details: tuple[str, ...]) -> str:
        listed = " · ".join(f"{detail} {counts[grade, detail]}" for detail in details if counts[grade, detail])
        return f"{counts[grade, name]}({listed})" if listed else str(counts[grade, name])

    posted = sum(counts[grade, status] for status in (RESOLVED, EXPLAINED, OPEN))
    fixed = counts[grade, RESOLVED] - counts[grade, NOT_DEFECT]
    # round()와 서식의 %는 62.5를 62로 내린다
    rate = f"{fixed}/{posted}({int(100 * fixed / posted + 0.5)}%)" if posted else "-"
    return (
        f"{grade}: 게시 {posted} · 해결 {part(RESOLVED, (NOT_DEFECT,))} · 소명 {part(EXPLAINED, REASONS)}"
        f" · 남음 {counts[grade, OPEN]} · 반영률 {rate}"
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--repo", required=True)
    parser.add_argument("--since", required=True, type=date.fromisoformat, metavar="YYYY-MM-DD")
    args = parser.parse_args(argv)
    try:
        pulls = merged_pulls(args.repo, args.since)
    except (RuntimeError, ValueError) as exc:
        print(f"PR 목록을 받지 못했다: {exc}", file=sys.stderr)
        return 1
    results, counts = Counter(), Counter()
    for pull in pulls:
        try:
            skipped, found = read_pull(args.repo, pull)
        except (RuntimeError, ValueError) as exc:
            print(f"PR #{pull['number']}을 읽지 못했다: {exc}", file=sys.stderr)
            skipped, found = FAILED, Counter()
        results[skipped] += 1
        counts += found
    print(f"{args.since}(UTC)부터 병합된 PR {len(pulls)}개 · 집계 {results['']}개")
    print("세지 않은 PR: " + " · ".join(f"{name} {results[name]}" for name in SKIPPED))
    for grade in ("P0", "P1"):
        print(grade_line(grade, counts))
    return 1 if results[FAILED] else 0


if __name__ == "__main__":
    sys.exit(main())
