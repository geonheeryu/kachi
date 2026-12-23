#!/usr/bin/env python3
"""PR 검토 봇(2단)의 입력을 모으고, 봇이 낸 구조화 결과를 검증해 코멘트로 쓴다.

봇은 코멘트 도구와 셸 없이 파일만 읽고 검토 결과를 JSON으로 출력한다. 회차, 지적 번호, 판정, 게시 범위는
봇이 아니라 이 스크립트가 정한다. 이 파일에는 명령만 있고, 명령이 쓰는 것은 github_api.py와 review_bot/에 있다.
명령은 아래 순서로 돌고, 모델은 stage가 만든 시스템 프롬프트와 스키마로 돈다.

  collect -> stage(bug, security) -> 모델 -> usage -> candidates -> stage(confirm) -> 모델 -> usage -> post

  collect     PR 정보, 작성자 코멘트, 이전 지적, diff를 --out 디렉터리에 쓴다. 검토할 것이 없는 실행이면 skip=true를 낸다
  stage       모델 단계 하나의 시스템 프롬프트를 --ref 커밋의 파일로 만들어 --out에 쓰고, 결과 스키마를 낸다
  usage       모델 단계가 남긴 실행 기록에서 측정 값을 꺼낸다
  candidates  두 리뷰어가 낸 새 P0·P1을 확인 호출이 읽을 파일로 --out 디렉터리에 쓴다
  post        환경 변수로 받은 결과를 검증해 인라인 코멘트와 요약 1개를 쓴다

Usage: python3 scripts/harness/pr_review.py collect --repo O/R --pr N --head SHA --out DIR
       python3 scripts/harness/pr_review.py stage --name bug --ref SHA --input DIR --out FILE
       python3 scripts/harness/pr_review.py usage
       python3 scripts/harness/pr_review.py candidates --out DIR
       python3 scripts/harness/pr_review.py post --repo O/R --pr N --head SHA
exit 0 완료
     1 post: 기대한 리뷰어의 결과가 하나라도 없거나 스키마와 맞지 않는다. 또는 리뷰가 읽은 요약이 바뀌었거나 그 판이나 seen을 받지 못했다
       candidates: PR_REVIEW_EXPECTED가 없거나, 쓸 수 있는 리뷰어의 결과가 없거나, candidates.json을 쓰지 못했다
       stage: 시스템 프롬프트를 만들지 못했다
     2 인자가 틀렸다
"""
from __future__ import annotations

import argparse
import json
import os
import re
import sys
from pathlib import Path

import github_api
from _utils import HarnessError
from review_bot.findings import build_review
from review_bot.patch import Patch, parse_paths, since_patch
from review_bot.prompt import CANDIDATES, CHANGED_PATHS, read_omitted, system_prompt, write_input
from review_bot.results import (
    EXECUTION_FILE, FINDING_FIELDS, REVIEWERS, STAGES, STAGE_LABELS, VERSION, expected_stages, fixed_cost, last_result, new_candidates,
    read_results, read_usage, result_version, schema_line,
)
from review_bot.results import RESULT_VARIABLES, UNFOUNDED  # noqa: F401  채점 실행기(review_eval/run.py)가 이 모듈에서 찾는다
from review_bot.stage1 import author_comments, compare_stage1, latest_author_comment
from review_bot.state import UNPUBLISHED, decide_post, has_stage1_gap, is_stale, read_summary, shows_verdict
from review_bot.summary import no_result_reason, post_inlines, render_incomplete, render_summary, unpublished_lines, write_summary


def collect(repo: str, pr: int, head: str, out: Path) -> int:
    """봇이 읽을 입력을 out에 쓰고, post가 받을 seen(작성자 코멘트의 최대 ID)과 version(읽은 요약의 판)을 낸다.

    옛 커밋의 실행이거나, 이 커밋을 이미 판정했고 그 뒤 작성자 코멘트와 1단 미확인 커밋이 없으면 skip=true를 내고 입력을 쓰지 않는다.
    """
    info = json.loads(github_api.gh(f"repos/{repo}/pulls/{pr}"))
    if is_stale(info, head):
        github_api.set_output("skip", "true")
        print("이 실행의 커밋이 PR의 현재 head가 아니다. 옛 커밋은 검토하지 않는다.")
        return 0
    comments = github_api.issue_comments(repo, pr)
    _, state, version = read_summary(comments)
    # 요약의 수정 시각이 아니라 상태에 적힌 ID와 비교한다. 미완료 요약을 쓴 실행이 그 앞의 소명을 본 것으로 만들지 않는다.
    seen = latest_author_comment(comments, info["user"]["login"])
    github_api.set_output("seen", str(seen))
    github_api.set_output("version", version)
    # 1단 결과 코멘트는 seen에 들지 않는다. 빠진 회차를 채운 뒤의 재실행이 다시 대조하게 한다.
    if shows_verdict(state, head) and seen <= state["seen"] and not has_stage1_gap(state["stage1"]):
        github_api.set_output("skip", "true")
        print("이전 회차가 이 커밋을 이미 검토했고 그 뒤 작성자 코멘트가 없다. 건너뛴다.")
        return 0
    github_api.set_output("skip", "false")

    full = Patch.parse(github_api.pr_diff(repo, pr))
    write_input(out, info, comments, state, full, since_patch(repo, state, head, full.paths))
    return 0


def post(repo: str, pr: int, head: str) -> int:
    """환경 변수의 결과로 인라인 코멘트와 요약을 쓴다. 할 일은 decide_post가 정한다.

    한 리뷰어만 결과를 냈으면 그 지적을 게시하고 미완료로 끝낸다. 확인 결과가 없는 것은 미완료가 아니다.
    """
    info = json.loads(github_api.gh(f"repos/{repo}/pulls/{pr}"))
    comments = github_api.issue_comments(repo, pr)
    summary, state, current = read_summary(comments)
    expected = expected_stages(os.environ)
    usage = {name: read_usage(os.environ, name) for name in STAGE_LABELS if name in expected}
    results = read_results(os.environ)
    judged = shows_verdict(state, head)
    read, seen = os.environ.get("PR_REVIEW_VERSION", ""), os.environ.get("PR_REVIEW_SEEN", "")
    # seen이 없는데 0으로 읽으면 작성자의 소명을 모두 버린다
    if not VERSION.fullmatch(read) or not re.fullmatch(r"[0-9]+", seen):
        print("PR_REVIEW_VERSION이나 PR_REVIEW_SEEN이 없거나 꼴이 맞지 않는다.", file=sys.stderr)
        read = ""
    made = result_version(read, head, os.environ)
    action = decide_post(info, head, results, judged, current, read, made)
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
        write_summary(repo, pr, summary, render_incomplete(summary["body"] if summary else None, info, head, usage))
        print("봇 결과가 하나도 없거나 스키마와 맞지 않는다. 미완료 요약을 썼다.", file=sys.stderr)
        return 1
    failed = next((name for name in REVIEWERS if name in expected and name not in results), None)
    incomplete = no_result_reason(f"{STAGE_LABELS[failed]}가", info, usage[failed]) if failed else ""
    full = Patch.parse(github_api.pr_diff(repo, pr))
    # 인라인 코멘트를 달기 전에 끝낸다. 인라인만 달리고 요약이 빠진 채 실행 전체를 다시 돌리면 판이 달라 다시 단다.
    since = since_patch(repo, state, head, full.paths)
    stage1 = compare_stage1(repo, pr, info, comments, head)
    author = (info.get("user") or {}).get("login") or ""
    explanations = "\n".join(c.get("body") or "" for c in author_comments(comments, author) if int(c.get("id") or 0) <= int(seen))
    review = build_review(
        results, state, head, full.paths, seen=int(seen), since_paths=since.paths, usage=usage, omitted=read_omitted(os.environ),
        stage1=stage1, incomplete=incomplete, version=made, explanations=explanations,
    )
    post_inlines(repo, pr, head, made, review["new"])
    write_summary(repo, pr, summary, render_summary(review))
    if incomplete:
        print(f"{incomplete} 다른 리뷰어의 지적을 게시하고 미완료로 끝낸다.", file=sys.stderr)
        return 1
    print(f"판정 {review['verdict']}, 회차 {review['round']}")
    return 0


def stage(name: str, ref: str, collected: Path, out: Path) -> int:
    """시스템 프롬프트를 out에 쓰고 omitted(상한을 넘겨 붙이지 않은 하위 REVIEW.md의 경로)와 schema(결과 스키마)를 한 줄 JSON으로 낸다.

    collected는 collect가 쓴 디렉터리다. 시스템 프롬프트를 만들지 못하면 둘 다 내지 않는다.
    """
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
        github_api.emit(key, line)
    return 0


def candidates(out: Path) -> int:
    """post와 같은 환경 변수로 읽은 결과의 새 P0·P1을 out의 CANDIDATES에 쓰고, 쓴 건수를 candidates로 낸다."""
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
    github_api.emit("candidates", str(len(items)))
    return 0


def usage() -> int:
    """돈 모델과, 그 모델의 실행 기록에 있는 turns, subtype, cost를 낸다. 기록에서 읽지 못한 값은 비어 있다."""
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
        github_api.emit(name, text if re.fullmatch(r"[A-Za-z0-9._-]+", text) else "")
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
