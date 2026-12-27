#!/usr/bin/env python3
"""PR이 건드린 경로와 파일 상태만 보고 위험 등급을 내고, 사람이 읽을 파일을 고른다.

규칙은 .agents/pr-risk-rules.json에 있다. 경로의 등급은 맞은 규칙 가운데 가장 엄한 것이고 맞은 규칙이 없으면 기본 등급이다.
파일 등급은 경로 등급 가운데 엄한 쪽이고(이름을 바꾼 파일은 옛 경로와 새 경로) PR 등급은 파일 등급의 최댓값이다.
파일 목록이나 규칙을 읽지 못하면 PR 등급은 high다. --apply가 없으면 결과를 출력만 한다.
--apply면 risk: 레이블 넷 가운데 계산한 등급 하나만 남기고, 등급 코멘트 하나를 덮어쓴다.

읽을 파일은 등급이 high 이상인 규칙이나 read가 true인 규칙에 맞은 파일이다.
주석과 테스트 이름만 바뀐 파일은 읽을 파일에서 빼고 따로 적는다. 등급은 바뀌지 않는다. --root의 저장소에 PR의 base 브랜치(origin)와 head 커밋이 있어야 가려낸다.

Usage: python3 scripts/harness/pr_risk.py --repo O/R --pr N [--root PATH] [--rules PATH] [--apply]
exit 0 완료, 1 레이블이나 코멘트를 쓰지 못함
"""
from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from urllib.parse import quote

import github_api
import wording_only
from _utils import HarnessError, git_paths
from check_docs import glob_to_regex
from review_bot.text import clean

MARKER = "<!-- pr-risk -->"
TIERS = ("low", "medium", "high", "review-guard")
READ_TIERS = ("high", "review-guard")
RISK_LABELS = {f"risk:{tier}" for tier in TIERS}
FILE_LIMIT = 30
UNDECIDED = "판정 불가"
WORDING_ONLY = "바뀐 파일이 모두 주석과 테스트 이름만 바뀌었다."
MIXED_NOTICE = "주석과 테스트 이름만 바뀐 파일이 다른 변경과 함께 있다. 다른 변경 때문에 고친 것이 아니면 PR을 따로 연다(`prompts/issue-create.md` 7절)"
DEFAULT_RULES = Path(__file__).resolve().parents[2] / ".agents" / "pr-risk-rules.json"


def load_rules(path: Path) -> dict:
    data = json.loads(Path(path).read_text(encoding="utf-8"))
    if data["default"] not in TIERS or any(rule["tier"] not in TIERS for rule in data["rules"]):
        raise ValueError("규칙 파일의 등급이 low, medium, high, review-guard 가운데 하나가 아니다")
    if any(not rule.get(key) for rule in data["rules"] for key in ("id", "reason", "paths")):
        raise ValueError("규칙에 id, reason, paths 가운데 빠진 것이 있다")
    rules = [{**rule, "patterns": [glob_to_regex(glob) for glob in rule["paths"]]} for rule in data["rules"]]
    return {"default": data["default"], "rules": rules}


def matched_by_path(item: dict, rules: list[dict]) -> list[list[dict]]:
    """경로마다 맞은 규칙. 이름을 바꾼 파일은 옛 경로와 새 경로 둘이다."""
    # glob을 옮긴 정규식의 `.`은 줄바꿈에 맞지 않는다. 이름에 줄바꿈이 든 파일도 자기 디렉터리의 규칙에 맞도록 빈칸으로 바꿔 댄다.
    names = [" ".join(name.splitlines()) for name in (item.get("filename"), item.get("previous_filename")) if name]
    usable = [rule for rule in rules if not rule.get("statuses") or item.get("status") in rule["statuses"]]
    return [[rule for rule in usable if any(pattern.match(name) for pattern in rule["patterns"])] for name in names]


def matched_rules(item: dict, rules: list[dict]) -> list[dict]:
    """파일 하나에 맞은 규칙. 어느 한 경로에라도 맞으면 든다."""
    per_path = matched_by_path(item, rules)
    return [rule for rule in rules if any(rule in found for found in per_path)]


def strictest(tiers: list[str], default: str) -> str:
    return max(tiers, key=TIERS.index) if tiers else default


def is_read(rule: dict) -> bool:
    return rule["tier"] in READ_TIERS or bool(rule.get("read"))


def classify(files: list[dict] | None, config: dict | None, same: set[str] | None = frozenset()) -> dict:
    """PR 등급, 사람이 읽을 파일(규칙별로 묶음), 표현만 바뀐 파일, 안내문을 정한다.

    same은 주석과 테스트 이름만 바뀐 파일의 경로이고, 가려내지 못했으면 None이다.
    review-guard 파일은 same에 있어도 읽을 파일에 남긴다.
    """
    if files is None or config is None:
        return {"tier": "high", "reason": UNDECIDED, "total": 0, "read": 0, "groups": [], "wording": [], "wording_only": False, "unsorted": False, "notices": []}
    groups: dict[str, dict] = {}
    notices: list[str] = []
    wording: list[str] = []
    unchanged = 0
    file_tiers = []
    read = 0
    for item in files:
        matched = matched_rules(item, config["rules"])
        # 경로마다 등급을 내고 엄한 쪽을 쓴다. 규칙에 맞지 않는 경로의 기본 등급이 다른 경로의 낮은 등급에 묻히지 않는다.
        per_path = matched_by_path(item, config["rules"])
        tier = strictest([strictest([rule["tier"] for rule in found], config["default"]) for found in per_path], config["default"])
        file_tiers.append(tier)
        name = str(item.get("filename", ""))
        if name in (same or ()):
            unchanged += 1
            if tier != "review-guard":
                wording.append(name)
                continue
        notices += [rule["notice"] for rule in matched if rule.get("notice") and rule["notice"] not in notices]
        read += any(is_read(rule) for rule in matched)
        for rule in filter(is_read, matched):
            groups.setdefault(rule["id"], {"rule": rule, "files": []})["files"].append(name)
    if 0 < unchanged < len(files):
        notices.append(MIXED_NOTICE)
    ordered = sorted(groups.values(), key=lambda group: -TIERS.index(group["rule"]["tier"]))
    return {
        "tier": strictest(file_tiers, config["default"]),
        "reason": "",
        "total": len(files),
        "read": read,
        "groups": ordered,
        "wording": wording,
        "wording_only": 0 < unchanged == len(files),
        "unsorted": same is None,
        "notices": notices,
    }


def render(result: dict) -> str:
    """등급 코멘트의 본문. 파일 이름은 PR이 정하는 값이라 한 줄로 줄이고 꺾쇠와 백틱을 바꿔 적는다."""
    if result["reason"]:
        head = f"등급: {result['tier']} · {result['reason']}"
    else:
        head = f"등급: {result['tier']} · 사람이 읽을 파일 {result['read']} / 전체 {result['total']}"
    lines = [MARKER, head, "", "경로와 파일 상태만 보고 정한 등급이다. 규칙은 `.agents/pr-risk-rules.json`에 있다."]
    if result["reason"]:
        lines.append("파일 목록이나 규칙을 읽지 못했다. 등급을 high로 둔다.")
    if result["unsorted"]:
        lines.append("주석과 테스트 이름만 바뀐 파일을 가려내지 못했다. 그런 파일도 읽을 파일에 들어 있다.")
    if result["wording_only"]:
        lines.append(WORDING_ONLY)
    for group in result["groups"]:
        rule = group["rule"]
        lines += ["", f"**{rule['id']}** ({rule['tier']}, {len(group['files'])}건) {rule['reason']}", *file_lines(group["files"])]
    if result["wording"]:
        summary = f"<details><summary>주석과 테스트 이름만 바뀐 파일 {len(result['wording'])}건</summary>"
        lines += ["", summary, "", *file_lines(result["wording"]), "", "</details>"]
    if result["notices"]:
        lines += ["", "**안내**"] + [f"- {notice}" for notice in result["notices"]]
    return "\n".join(lines) + "\n"


def file_lines(names: list[str]) -> list[str]:
    lines = ["- `" + clean(name, 300).replace("`", "'") + "`" for name in names[:FILE_LIMIT]]
    return lines + ([f"- 그 밖 {len(names) - FILE_LIMIT}건은 적지 않았다."] if len(names) > FILE_LIMIT else [])


def label_changes(current: set[str], tier: str) -> tuple[list[str], list[str]]:
    """더할 레이블과 뺄 레이블. risk: 레이블 넷 밖의 레이블은 건드리지 않는다."""
    target = f"risk:{tier}"
    add = [] if target in current else [target]
    return add, sorted((current & RISK_LABELS) - {target})


def find_own_comment(comments: list[dict]) -> dict | None:
    """워크플로 계정이 쓴 등급 코멘트. 다른 계정이 marker를 흉내 낸 코멘트는 무시한다."""
    for comment in reversed(comments):
        login = (comment.get("user") or {}).get("login")
        if login == github_api.BOT_LOGIN and (comment.get("body") or "").startswith(MARKER):
            return comment
    return None


def fetch_files(repo: str, pr: int) -> list[dict] | None:
    """PR의 파일 목록. 목록 API는 3,000개까지만 주므로 받은 수가 PR의 파일 수와 다르면 받지 못한 것으로 본다."""
    try:
        expected = int(github_api.gh(f"repos/{repo}/pulls/{pr}", "--jq", ".changed_files"))
        out = github_api.gh(f"repos/{repo}/pulls/{pr}/files", "--paginate", "--jq", ".[] | {filename, previous_filename, status, sha} | @json")
        files = [json.loads(line) for line in out.split("\n") if line.strip()]
    except (RuntimeError, ValueError):
        return None
    return files if len(files) == expected else None


def wording_only_files(root: Path, repo: str, pr: int, files: list[dict]) -> set[str] | None:
    """주석과 테스트 이름만 바뀐 파일의 경로. 비교하지 못하면 None이다.

    base는 base 브랜치의 끝이다. PR의 base.sha는 base 브랜치가 움직인 뒤에도 옛 값일 수 있다.
    파일 목록과 head를 읽는 사이에 push가 있었으면 둘의 내용이 다르다. blob이 목록과 같은 파일만 돌려준다.
    """
    try:
        base, head = json.loads(github_api.gh(f"repos/{repo}/pulls/{pr}", "--jq", "[.base.ref, .head.sha] | @json"))
        same = {verdict.path for verdict in wording_only.judge(root, f"refs/remotes/origin/{base}", head) if verdict.same}
        blobs = {path: meta.split(" ")[2] for meta, path in (entry.split("\t", 1) for entry in git_paths("ls-tree", "-r", "--full-tree", head, cwd=root))}
        return {item["filename"] for item in files if item["filename"] in same and item.get("sha") == blobs[item["filename"]]}
    except (HarnessError, RuntimeError, ValueError) as exc:
        print(f"주석과 테스트 이름만 바뀐 파일을 가려내지 못했다: {exc}", file=sys.stderr)
        return None


def apply(repo: str, pr: int, result: dict) -> None:
    gh = github_api.gh
    current = {line for line in gh(f"repos/{repo}/issues/{pr}/labels", "--paginate", "--jq", ".[].name").split("\n") if line}
    add, remove = label_changes(current, result["tier"])
    if add:
        gh(f"repos/{repo}/issues/{pr}/labels", "-X", "POST", "--input", "-", stdin=json.dumps({"labels": add}))
    for name in remove:
        gh(f"repos/{repo}/issues/{pr}/labels/{quote(name, safe='')}", "-X", "DELETE")
    own = find_own_comment(github_api.issue_comments(repo, pr))
    payload = json.dumps({"body": render(result)})
    if own:
        gh(f"repos/{repo}/issues/comments/{own['id']}", "-X", "PATCH", "--input", "-", stdin=payload)
    else:
        gh(f"repos/{repo}/issues/{pr}/comments", "-X", "POST", "--input", "-", stdin=payload)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--repo", required=True)
    parser.add_argument("--pr", required=True, type=int)
    parser.add_argument("--root", type=Path, default=Path.cwd())
    parser.add_argument("--rules", type=Path, default=DEFAULT_RULES)
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args(argv)
    try:
        config = load_rules(args.rules)
    except (OSError, ValueError, KeyError, TypeError):
        config = None
    files = fetch_files(args.repo, args.pr)
    same = wording_only_files(args.root, args.repo, args.pr, files) if files else frozenset()
    result = classify(files, config, same)
    if not args.apply:
        print(render(result), end="")
        return 0
    try:
        apply(args.repo, args.pr, result)
    except (RuntimeError, ValueError) as exc:
        print(f"등급 {result['tier']}을 쓰지 못했다: {exc}", file=sys.stderr)
        return 1
    print(f"등급 {result['tier']}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
