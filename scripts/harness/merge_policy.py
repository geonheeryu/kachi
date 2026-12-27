#!/usr/bin/env python3
"""PR을 사용자 없이 병합해도 되는지 판정한다. 병합하지 않고 결과만 출력한다.

종류와 종류마다의 상태(off, observe, active)는 .agents/merge-policy.json에 있다. 조건은 docs/자동병합.md에 있다.
지금 `main`과, 그 `main`에 PR의 head를 합친 결과의 파일 내용을 비교한다. 합친 결과는 저장소에 커밋 객체로만 만들고 브랜치는 바꾸지 않는다.
정책, 등급 규칙, 이 스크립트는 `main`의 것으로 돌린다. PR의 것으로 돌리면 PR이 자기 판정을 바꿀 수 있다.

Usage: python3 scripts/harness/merge_policy.py --repo O/R --pr N [--root PATH] [--policy PATH] [--rules PATH]
첫 줄은 decision=merge, decision=observe(병합할 조건을 채웠지만 종류가 observe), decision=user 가운데 하나다. user면 사유를 한 줄에 하나씩 적는다.
exit 0 판정함, 2 판정하지 못함(API나 git 실패)
"""
from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

import github_api
import pr_risk
import wording_only
from _utils import HarnessError, git
from review_bot.stage1 import latest_author_comment
from review_bot.state import has_stage1_gap, read_summary, shows_verdict

MODES = ("off", "observe", "active")
KIND = "kotlin-wording"
CHECKS = ("harness", "test", "e2e")
PASSED = "통과"
NEEDS_CONFIRMATION = "<!-- needs-confirmation -->"
# squash 커밋의 글은 PR의 제목과 본문이다. 이 표시가 들면 병합한 커밋의 CI가 돌지 않는다
SKIP_CI = re.compile(r"\[(?:skip ci|ci skip|no ci|skip actions|actions skip)\]|^skip-checks:\s*true", re.IGNORECASE | re.MULTILINE)
AGENTS_DIR = Path(__file__).resolve().parents[2] / ".agents"


def load_mode(path: Path) -> str:
    """종류 KIND의 상태."""
    modes = {kind["id"]: kind["mode"] for kind in json.loads(path.read_text(encoding="utf-8"))["kinds"]}
    if set(modes) != {KIND} or modes[KIND] not in MODES:
        raise ValueError(f"정책 파일의 종류는 {KIND} 하나이고 상태는 {', '.join(MODES)} 가운데 하나다")
    return modes[KIND]


def decide(mode: str, reasons: list[str]) -> str:
    if reasons or mode == "off":
        return "user"
    return "merge" if mode == "active" else "observe"


def merged_verdicts(root: Path, main: str, head: str) -> list[wording_only.Verdict] | None:
    """지금 `main`과, 그 `main`에 head를 합친 결과를 비교한다. 충돌하면 None이다.

    GitHub이 만든 refs/pull/N/merge는 `main`이 움직인 뒤에도 옛 `main`과 합친 것일 수 있어 쓰지 않는다.
    """
    git("fetch", "--quiet", "--no-tags", "origin", main, head, cwd=root)
    merged = git("merge-tree", "--write-tree", "--no-messages", main, head, cwd=root, check=False)
    if merged.returncode == 1:
        return None
    if merged.returncode != 0:
        raise HarnessError(f"git merge-tree 실패({merged.returncode}): {merged.stderr.strip()}")
    identity = ("-c", "user.name=merge-policy", "-c", "user.email=merge-policy@localhost")
    commit = git(*identity, "commit-tree", merged.stdout.strip(), "-p", main, "-p", head, "-m", "merge", cwd=root).stdout.strip()
    return wording_only.judge(root, main, commit)


def pull_reasons(repo: str, info: dict) -> list[str]:
    owner = repo.split("/")[0]
    checks = [
        (info["state"] != "open" or info["draft"], "열린 ready PR이 아님"),
        (info["base"]["ref"] != "main", "base가 main이 아님"),
        ((info["head"]["repo"] or {}).get("full_name") != repo or info["user"]["login"] != owner, "저장소 소유자가 이 저장소의 브랜치로 연 PR이 아님"),
        (SKIP_CI.search(f"{info['title']}\n\n{info['body'] or ''}") is not None, "제목이나 본문에 CI를 건너뛰는 표시가 있음"),
    ]
    return [reason for failed, reason in checks if failed]


def file_reasons(verdicts: list[wording_only.Verdict] | None, rules: list[dict]) -> list[str]:
    """종류에 들지 않는 파일. 아키텍처 테스트처럼 변경을 판정하는 파일은 주석만 바뀌어도 들지 않는다."""
    if verdicts is None:
        return ["`main`과 충돌함"]
    if not verdicts:
        return ["바뀐 파일이 없음"]
    changed = sum(not verdict.same for verdict in verdicts)
    guarded = sum(
        any(rule["tier"] == "review-guard" for rule in pr_risk.matched_rules({"filename": verdict.path, "status": "modified"}, rules))
        for verdict in verdicts
    )
    reasons = [f"주석과 테스트 이름 말고도 바뀐 파일 {changed}개"] if changed else []
    return reasons + ([f"review-guard 파일 {guarded}개"] if guarded else [])


def check_reasons(runs: list[dict]) -> list[str]:
    """이름마다 가장 최근 실행만 본다."""
    latest: dict[str, dict] = {}
    for run in sorted(runs, key=lambda run: run["id"]):
        if run["app"] == "github-actions":
            latest[run["name"]] = run
    return [f"통과하지 않은 검사: {name}" for name in CHECKS if latest.get(name, {}).get("conclusion") != "success"]


def review_reasons(info: dict, comments: list[dict], inlines: list[str], reviews: list[dict]) -> list[str]:
    head, author = info["head"]["sha"], info["user"]["login"]
    _, state, _ = read_summary(comments)
    if not shows_verdict(state, head):
        reasons = ["검토 봇이 head 커밋의 판정을 내지 않음"]
    else:
        checks = [
            (state["verdict"] != PASSED, f"검토 봇의 판정이 {PASSED}가 아님"),
            (has_stage1_gap(state["stage1"]), "1단 리뷰를 거치지 않았거나 확인하지 못한 커밋이 있음"),
            (latest_author_comment(comments, author) > state["seen"], "검토 봇이 읽지 않은 작성자 코멘트가 있음"),
        ]
        reasons = [reason for failed, reason in checks if failed]
    bodies = [(comment.get("body") or "") for comment in comments]
    if any(body.startswith(NEEDS_CONFIRMATION) and "\n### " in body for body in bodies):
        reasons.append("확인 필요 항목이 있음")
    if any(login != github_api.BOT_LOGIN for login in inlines):
        reasons.append("검토 봇이 아닌 계정의 인라인 코멘트가 있음")
    latest = {review["login"]: review["state"] for review in reviews if review["state"] in ("APPROVED", "CHANGES_REQUESTED", "DISMISSED")}
    if "CHANGES_REQUESTED" in latest.values():
        reasons.append("변경을 요청한 리뷰가 있음")
    return reasons


def lines(path: str, query: str) -> list:
    return github_api.json_lines(github_api.gh(path, "--paginate", "--jq", f"{query} | @json"))


def judge(root: Path, repo: str, pr: int, rules: list[dict]) -> list[str]:
    """사용자가 병합해야 하는 사유. 비어 있으면 종류 KIND의 조건을 모두 채웠다."""
    info = json.loads(github_api.gh(f"repos/{repo}/pulls/{pr}"))
    reasons = pull_reasons(repo, info)
    if reasons:
        return reasons
    head = info["head"]["sha"]
    main = json.loads(github_api.gh(f"repos/{repo}/git/ref/heads/main"))["object"]["sha"]
    reasons = file_reasons(merged_verdicts(root, main, head), rules)
    if reasons:
        return reasons
    runs = lines(f"repos/{repo}/commits/{head}/check-runs", ".check_runs[] | {id, name, conclusion, app: .app.slug}")
    inlines = lines(f"repos/{repo}/pulls/{pr}/comments", ".[] | .user.login")
    reviews = lines(f"repos/{repo}/pulls/{pr}/reviews", ".[] | {login: .user.login, state}")
    return check_reasons(runs) + review_reasons(info, github_api.issue_comments(repo, pr), inlines, reviews)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--repo", required=True)
    parser.add_argument("--pr", required=True, type=int)
    parser.add_argument("--root", type=Path, default=Path.cwd())
    parser.add_argument("--policy", type=Path, default=AGENTS_DIR / "merge-policy.json")
    parser.add_argument("--rules", type=Path, default=AGENTS_DIR / "pr-risk-rules.json")
    args = parser.parse_args(argv)
    try:
        mode = load_mode(args.policy)
        reasons = judge(args.root, args.repo, args.pr, pr_risk.load_rules(args.rules)["rules"])
    except (HarnessError, RuntimeError, OSError, ValueError, KeyError, TypeError) as exc:
        print(f"판정하지 못함: {exc}", file=sys.stderr)
        return 2
    print(f"decision={decide(mode, reasons)}")
    for reason in reasons or (["종류가 꺼져 있음"] if mode == "off" else []):
        print(reason)
    return 0


if __name__ == "__main__":
    sys.exit(main())
