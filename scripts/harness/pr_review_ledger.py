#!/usr/bin/env python3
"""병합된 PR의 리뷰 기록을 읽어 집계와 후보를 표준 출력에 낸다. 읽기 전용이다.

봇 요약의 상태 주석(scripts/harness/pr_review.py)과 git 이력만 읽고, 파일이나 GitHub에 쓰지 않는다.
결정은 docs/decisions/041-pr-위험-등급과-레이블.md에 있다.

  stats       등급·규칙별 PR 수와 P0·P1 수, 지적 상태 비율, 병합 뒤 revert 수, 후속 수정의 하한과 상한
  candidates  해결된 P0·P1에서 결함 이력 후보 줄, 두 PR 이상에서 소명된 지적에서 exclusions 후보

후속 수정의 하한은 PR 본문의 `원인 PR: #N` 신고 수다. 상한은 뒤 PR이 앞 PR이 쓴 줄을 다시 고친 수이고
(git blame 기준) 기능 개발도 포함한다.

Usage: python3 scripts/harness/pr_review_ledger.py stats --repo O/R [--limit N] [--json]
       python3 scripts/harness/pr_review_ledger.py candidates --repo O/R [--limit N]
"""
from __future__ import annotations

import argparse
import json
import re
import subprocess
import sys
from collections import Counter, defaultdict
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import pr_review  # noqa: E402

CAUSE = re.compile(r"원인 PR:\s*#(\d+)")
GRADES = ("P0", "P1")
STATUSES = (pr_review.RESOLVED, pr_review.EXPLAINED, pr_review.OPEN)
UNFILLED = "(확인 방법을 적는다)"


def gh_read(*args: str) -> str:
    done = subprocess.run(["gh", "api", *args], capture_output=True, text=True)
    if done.returncode != 0:
        raise SystemExit(f"gh api {args[0]} 실패: {done.stderr.strip()}")
    return done.stdout


def git(*args: str) -> str:
    done = subprocess.run(["git", *args], capture_output=True, text=True)
    if done.returncode != 0:
        # 빈 출력을 결함 0건으로 읽지 않게 멈춘다
        raise SystemExit(f"git {args[0]} 실패: {done.stderr.strip()}")
    return done.stdout


def fetch_merged(repo: str, limit: int) -> list[dict]:
    """기본 브랜치에 병합된 PR. 다른 브랜치에 병합된 PR의 커밋은 로컬 기본 브랜치 이력에 없을 수 있다."""
    default = gh_read(f"repos/{repo}", "--jq", ".default_branch").strip()
    out = gh_read(
        f"repos/{repo}/pulls?state=closed&base={default}&per_page=100", "--paginate",
        "--jq", ".[] | select(.merged_at != null) | @json",
    )
    prs = sorted(pr_review.json_lines(out), key=lambda p: p["merged_at"])[-limit:]
    merged = []
    for pr in prs:
        comments = pr_review.json_lines(
            gh_read(f"repos/{repo}/issues/{pr['number']}/comments", "--paginate", "--jq", ".[] | @json")
        )
        summary = pr_review.find_previous_summary(comments)
        merged.append({
            "number": pr["number"],
            "title": pr.get("title", ""),
            "body": pr.get("body") or "",
            "merge_commit_sha": pr.get("merge_commit_sha") or "",
            "state": pr_review.parse_state(summary["body"]) if summary else None,
        })
    return merged


def findings(pr: dict) -> list[dict]:
    return [f for f in (pr.get("state") or {}).get("findings", []) if f.get("grade") in GRADES]


def tier_of(pr: dict) -> str:
    return ((pr.get("state") or {}).get("risk") or {}).get("tier") or "기록 없음"


def is_revert(message: str) -> bool:
    return message.startswith('Revert "') or "This reverts commit" in message


def ratio(part: int, whole: int) -> str:
    return f"{part / whole:.0%}" if whole else "-"


def compute_stats(prs: list[dict], reverts: int, upper: int) -> dict:
    by_tier: dict[str, Counter] = defaultdict(Counter)
    by_rule: dict[str, Counter] = defaultdict(Counter)
    status_count: Counter = Counter()
    for pr in prs:
        tier = tier_of(pr)
        grades = Counter(f["grade"] for f in findings(pr))
        by_tier[tier]["PR"] += 1
        by_tier[tier].update(grades)
        for rule in ((pr.get("state") or {}).get("risk") or {}).get("rules", {}):
            by_rule[rule]["PR"] += 1
            by_rule[rule].update(grades)
        status_count.update(f["status"] for f in findings(pr))
    total = sum(status_count.values())
    lower = sum(1 for pr in prs if CAUSE.search(pr.get("body") or ""))
    return {
        "prs": len(prs),
        "by_tier": {k: dict(v) for k, v in sorted(by_tier.items())},
        "by_rule": {k: dict(v) for k, v in sorted(by_rule.items())},
        "statuses": {s: status_count[s] for s in STATUSES},
        "status_ratio": {s: ratio(status_count[s], total) for s in STATUSES},
        "reverts": reverts,
        "follow_up_lower": lower,
        "follow_up_upper": upper,
    }


def count_reverts(ref: str = "origin/main") -> int:
    messages = git("log", ref, "--format=%B%x00").split("\x00")
    return sum(1 for m in messages if is_revert(m.strip()))


def follow_up_pairs(blamed: dict[int, set[str]], sha_to_pr: dict[str, int]) -> set[tuple[int, int]]:
    """(앞 PR, 뒤 PR). 뒤 PR이 고친 줄을 처음 쓴 커밋이 앞 PR의 병합 커밋이면 한 쌍이다."""
    pairs = set()
    for later, shas in blamed.items():
        for sha in shas:
            earlier = sha_to_pr.get(sha)
            if earlier is not None and earlier != later:
                pairs.add((earlier, later))
    return pairs


def blamed_commits(sha: str) -> set[str]:
    """병합 커밋이 고치거나 지운 줄을 처음 쓴 커밋들."""
    shas = set()
    diff = git("diff", "-U0", f"{sha}^", sha)
    path = None
    for line in diff.splitlines():
        if line.startswith("--- a/"):
            path = line[6:]
        elif line.startswith("--- "):
            path = None
        m = re.match(r"^@@ -(\d+)(?:,(\d+))? ", line)
        if m and path:
            start, count = int(m.group(1)), int(m.group(2) or 1)
            if count == 0:
                continue
            blame = git("blame", "-l", "-s", "-L", f"{start},{start + count - 1}", f"{sha}^", "--", path)
            shas.update(b.split()[0].lstrip("^") for b in blame.splitlines() if b.strip())
    return shas


def follow_up_upper(prs: list[dict]) -> int:
    sha_to_pr = {pr["merge_commit_sha"]: pr["number"] for pr in prs if pr["merge_commit_sha"]}
    blamed = {pr["number"]: blamed_commits(pr["merge_commit_sha"]) for pr in prs if pr["merge_commit_sha"]}
    return len(follow_up_pairs(blamed, sha_to_pr))


def cell(text: str) -> str:
    """결함 이력 한 칸. 칸 구분자와 줄바꿈이 들어가지 않게 한다."""
    return " ".join(str(text).replace(" · ", ", ").split())


def candidate_lines(prs: list[dict]) -> list[str]:
    lines = []
    for pr in prs:
        for f in findings(pr):
            if f["status"] == pr_review.RESOLVED:
                lines.append(
                    f"- `{cell(f['path'])}` · {cell(f['text'])} · {UNFILLED} · PR #{pr['number']} {f['id']}"
                )
    return lines


def repeated_explanations(prs: list[dict]) -> list[str]:
    seen: dict[str, set[int]] = defaultdict(set)
    for pr in prs:
        for f in findings(pr):
            if f["status"] == pr_review.EXPLAINED:
                seen[cell(f["text"])].add(pr["number"])
    return [f"- {text} (PR {', '.join(f'#{n}' for n in sorted(nums))})" for text, nums in seen.items() if len(nums) > 1]


def print_stats(stats: dict) -> None:
    print(f"병합된 PR {stats['prs']}개")
    for title, table in (("등급별", stats["by_tier"]), ("규칙별", stats["by_rule"])):
        print(f"\n{title}")
        for key, counts in table.items():
            print(f"- {key}: PR {counts.get('PR', 0)} · P0 {counts.get('P0', 0)} · P1 {counts.get('P1', 0)}")
    s, r = stats["statuses"], stats["status_ratio"]
    print("\n지적 상태: " + " · ".join(f"{k} {s[k]}({r[k]})" for k in STATUSES))
    print(f"병합 뒤 revert: {stats['reverts']}")
    print(f"후속 수정: 하한 {stats['follow_up_lower']}(원인 PR 신고), 상한 {stats['follow_up_upper']}(같은 줄 재수정, 기능 개발 포함)")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    sub = parser.add_subparsers(dest="command", required=True)
    for name in ("stats", "candidates"):
        one = sub.add_parser(name)
        one.add_argument("--repo", required=True)
        one.add_argument("--limit", type=int, default=100)
        if name == "stats":
            one.add_argument("--json", action="store_true")
    args = parser.parse_args(argv)
    prs = fetch_merged(args.repo, args.limit)
    if args.command == "stats":
        stats = compute_stats(prs, count_reverts(), follow_up_upper(prs))
        if args.json:
            print(json.dumps(stats, ensure_ascii=False, indent=2))
        else:
            print_stats(stats)
        return 0
    print("결함 이력 후보(.agents/pr-review-defect-history.md, 확인 방법을 채워 PR로 반영)")
    print("\n".join(candidate_lines(prs)) or "없음")
    print("\nexclusions 후보(두 PR 이상에서 소명됨)")
    print("\n".join(repeated_explanations(prs)) or "없음")
    return 0


if __name__ == "__main__":
    sys.exit(main())
