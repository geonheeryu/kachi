#!/usr/bin/env python3
"""PR의 위험 등급을 규칙으로 계산한다. 모델을 부르지 않는다.

규칙의 원본은 .agents/pr-risk-rules.json이고 결정은 docs/decisions/041-pr-위험-등급과-레이블.md에 있다.
파일 등급은 맞은 규칙 가운데 가장 엄한 것, PR 등급은 파일 등급의 최댓값이다. 계산이 실패하면 high다.
표준 라이브러리만 쓴다. 이 계산은 쓰기 권한이 있는 job에서 PR이 정한 파일을 읽는다.

  local  커밋 하나의 diff로 계산해 JSON을 표준 출력에 쓴다. 규칙을 과거 PR에 대어 볼 때 쓴다.

Usage: python3 scripts/harness/pr_risk.py local --rev <커밋> [--body-file <PR 본문>] [--rules <규칙 JSON>]
"""
from __future__ import annotations

import argparse
import json
import re
import subprocess
import sys
from pathlib import Path
from typing import Callable

TIERS = ("low", "medium", "high", "review-guard")
RANK = {tier: index for index, tier in enumerate(TIERS)}
DEFAULT_RULES = Path(__file__).resolve().parents[2] / ".agents" / "pr-risk-rules.json"
UNDECIDABLE = "판정 불가"
EMPTY_BLOB = "e69de29bb2d1d6434b8b29ae775ad8c2e48c5391"
RAN, NOT_RUN, FAILED, PROFILE_REJECTED, MISSING = "실행 신고", "미실행", "실패", "프로파일 불인정", "누락"
RUN_HEAD, NOT_RUN_HEAD = "- 실행: ", "- 미실행: "
GRADLE_TASK = re.compile(r"(?<![\w-]):[\w-]+(?::[\w-]+)+")
PROFILE = re.compile(r"-P[\w.]*profile=(\S+)")
HUNK = re.compile(r"^@@ -(\d+)(?:,\d+)? \+(\d+)(?:,\d+)? @@")
YAML_KEY = re.compile(r"""^\s*(?:-\s+)?(["']?)([^\s#"':][^#"':]*?)\1\s*:(?:\s|$)""")

Content = Callable[[str, str], "str | None"]


def strictest(tiers):
    return max(tiers, key=RANK.__getitem__)


def glob_regex(pattern: str) -> re.Pattern:
    """`**`는 디렉터리 여럿(0개 포함), `*`와 `?`는 한 경로 조각 안이다."""
    out, i = [], 0
    while i < len(pattern):
        if pattern.startswith("**/", i):
            out.append("(?:.*/)?")
            i += 3
        elif pattern.startswith("**", i):
            out.append(".*")
            i += 2
        elif pattern[i] == "*":
            out.append("[^/]*")
            i += 1
        elif pattern[i] == "?":
            out.append("[^/]")
            i += 1
        else:
            out.append(re.escape(pattern[i]))
            i += 1
    return re.compile("".join(out) + r"\Z")


def glob_match(path: str, pattern: str) -> bool:
    return bool(glob_regex(pattern).match(path))


def any_glob(path: str, patterns) -> bool:
    return any(glob_match(path, p) for p in patterns)


def parse_unified_diff(text: str) -> list[dict]:
    """git diff 출력을 파일 항목 `filename`, `previous_filename`, `status`, `patch`로 나눈다."""
    files = []
    for section in re.split(r"(?m)^(?=diff --git )", text):
        m = re.match(r"diff --git a/(.+?) b/(.+)\n", section)
        if not m:
            continue
        old, new = m.groups()
        header, _, body = section.partition("\n@@")
        if re.search(r"(?m)^new file mode", header):
            status = "added"
        elif re.search(r"(?m)^deleted file mode", header):
            status = "removed"
        elif old != new:
            status = "renamed"
        else:
            status = "modified"
        patch = ("@@" + body) if body else None
        if patch is None and "Binary files" not in header and status != "removed":
            patch = ""
        files.append({
            "filename": new,
            "previous_filename": old if old != new else None,
            "status": status,
            "patch": patch,
        })
    return files


def changed_lines(patch: str) -> list[tuple[str, int, str]]:
    """(쪽, 줄 번호(0부터), 내용). 삭제 줄은 base, 추가 줄은 head 기준이다."""
    out, old, new = [], 0, 0
    for line in (patch or "").splitlines():
        m = HUNK.match(line)
        if m:
            old, new = int(m.group(1)) - 1, int(m.group(2)) - 1
            continue
        if line.startswith("\\"):
            continue
        if line.startswith("-"):
            out.append(("base", old, line[1:]))
            old += 1
        elif line.startswith("+"):
            out.append(("head", new, line[1:]))
            new += 1
        else:
            old += 1
            new += 1
    return out


def yaml_unresolvable(lines: list[str]) -> bool:
    """들여쓰기만으로 키 경로를 풀 수 없는 꼴이면 참이다. 참이면 파일 단위로 판정한다."""
    for line in lines:
        stripped = line.strip()
        if not stripped or stripped.startswith("#"):
            continue
        if stripped == "---" or stripped.startswith("--- ") or "\t" in line[: len(line) - len(line.lstrip())]:
            return True
        value = stripped.split(" #", 1)[0]
        if re.search(r"(?:^|:\s|-\s)[&*][A-Za-z_][\w-]*\s*$", value) or "<<:" in value:
            return True
        if re.search(r":\s*[|>][+-]?\d*\s*$", value):
            return True
        unquoted = re.sub(r"\"[^\"]*\"|'[^']*'", "", value)
        if unquoted.count("{") != unquoted.count("}") or unquoted.count("[") != unquoted.count("]"):
            return True
    return False


def indent(line: str) -> int:
    return len(line) - len(line.lstrip(" "))


def yaml_ancestor(lines: list[str], index: int) -> str | None:
    """index 줄의 키 경로(`a.b.c`). 주석·빈 줄은 그 자리를 감싸는 키까지다. 풀 수 없으면 None."""
    if index >= len(lines) or yaml_unresolvable(lines):
        return None
    line = lines[index]
    path = []
    blank = not line.strip() or line.strip().startswith("#")
    m = None if blank else YAML_KEY.match(line)
    if m:
        path.append(m.group(2).strip())
    level = indent(line) if line.strip() else 10 ** 6
    for j in range(index - 1, -1, -1):
        above = lines[j]
        if not above.strip() or above.strip().startswith("#"):
            continue
        k = indent(above)
        if k >= level:
            continue
        level = k
        if not above.lstrip().startswith("- "):
            key = YAML_KEY.match(above)
            if key:
                path.insert(0, key.group(2).strip())
        if k == 0:
            break
    return ".".join(path)


def under_prefix(key_path: str, prefixes) -> bool:
    """key_path가 prefix 아래이거나, prefix의 조상 키라 그 아래 전체의 경로를 바꿀 수 있으면 참이다."""
    return any(
        key_path == p or key_path.startswith(p + ".") or (key_path and p.startswith(key_path + "."))
        for p in prefixes
    )


def yaml_rule_hits(entry: dict, prefixes, content: Content | None) -> bool:
    """바뀐 줄 하나라도 prefixes 아래면 참. 키를 풀 수 없으면 파일이 바뀐 것만으로 참이다."""
    if content is None:
        return True
    cache: dict[str, list[str] | None] = {}
    for side, number, _ in changed_lines(entry.get("patch") or ""):
        path = (entry.get("previous_filename") or entry["filename"]) if side == "base" else entry["filename"]
        if side not in cache:
            text = content(side, path)
            cache[side] = None if text is None else text.splitlines()
        lines = cache[side]
        if lines is None:
            return True
        key_path = yaml_ancestor(lines, number)
        if key_path is None or under_prefix(key_path, prefixes):
            return True
    return False


def left_paths(rule: dict, entry: dict) -> bool:
    """파일이 지워졌거나, 이름이 바뀌어 규칙의 경로 밖으로 나갔으면 참이다(`src/test`에서 `src/realTest`로 옮김)."""
    if entry.get("status") == "removed":
        return True
    old = entry.get("previous_filename")
    patterns = rule.get("paths", [])
    return bool(old) and any_glob(old, patterns) and not any_glob(entry["filename"], patterns)


def no_content_change(entry: dict) -> bool:
    """GitHub이 patch를 주지 않았지만 내용 변경이 없는 파일. 순수 이름 변경과 빈 파일 추가다."""
    if int(entry.get("changes", -1) or 0) != 0:
        return False
    return entry.get("status") == "renamed" or (entry.get("status") == "added" and entry.get("sha") == EMPTY_BLOB)


def rule_matches(rule: dict, entry: dict, content: Content | None) -> bool:
    paths = [entry["filename"]] + ([entry["previous_filename"]] if entry.get("previous_filename") else [])
    if not any(any_glob(p, rule.get("paths", [])) for p in paths):
        return False
    if rule.get("removed_files") and not left_paths(rule, entry):
        return False
    changes = changed_lines(entry.get("patch") or "")
    if "lines" in rule:
        patterns = [re.compile(p) for p in rule["lines"]]
        if not any(p.search(text) for _, _, text in changes for p in patterns):
            return False
    if "added_lines" in rule:
        patterns = [re.compile(p) for p in rule["added_lines"]]
        if not any(p.search(text) for side, _, text in changes if side == "head" for p in patterns):
            return False
    if "yaml_keys" in rule:
        return yaml_rule_hits(entry, rule["yaml_keys"], content)
    return True


def test_section(body: str) -> list[str]:
    lines, inside = [], False
    for line in (body or "").splitlines():
        if line.startswith("## "):
            inside = line.strip() == "## 테스트"
            continue
        if inside:
            lines.append(line.rstrip())
    return lines


def parse_reports(body: str) -> list[dict]:
    """`## 테스트` 절의 실행·미실행 줄. 줄 머리로만 판정한다(`미실행:`이 `실행:`을 포함한다)."""
    reports = []
    for line in test_section(body):
        if line.startswith(RUN_HEAD):
            rest = line[len(RUN_HEAD):]
            command, _, result = rest.rpartition(" -> ")
            command = command or rest
            kind = "run"
        elif line.startswith(NOT_RUN_HEAD):
            command, result, kind = line[len(NOT_RUN_HEAD):], "", "not_run"
        else:
            continue
        profile = PROFILE.search(command)
        reports.append({
            "kind": kind,
            "tasks": GRADLE_TASK.findall(command),
            "passed": result.strip() == "통과",
            "profile": profile.group(1) if profile else "default",
            "line": line,
        })
    return reports


def check_status(task: str, accepted: set[str], reports: list[dict]) -> tuple[str, str]:
    mine = [r for r in reports if task in r["tasks"]]
    runs = [r for r in mine if r["kind"] == "run"]
    for r in runs:
        if r["passed"] and r["profile"] in accepted:
            return RAN, r["profile"]
    for r in runs:
        if r["passed"]:
            return PROFILE_REJECTED, r["profile"]
    if runs:
        return FAILED, runs[0]["profile"]
    if any(r["kind"] == "not_run" for r in mine):
        return NOT_RUN, ""
    return MISSING, ""


def changed_count(entry: dict) -> int:
    if "additions" in entry or "deletions" in entry:
        return int(entry.get("additions") or 0) + int(entry.get("deletions") or 0)
    return len(changed_lines(entry.get("patch") or ""))


def is_oversized(files: list[dict], rules: dict) -> bool:
    limit = rules.get("oversized", {})
    lines = sum(changed_count(f) for f in files)
    return len(files) > limit.get("files", 300) or lines > limit.get("lines", 20000)


def undecidable(reason: str) -> dict:
    """등급을 계산하지 못한 결과. 사람이 읽도록 high로 둔다."""
    return {
        "tier": "high", "reason": f"{UNDECIDABLE}: {reason}", "files": [], "rules": {}, "checks": [],
        "read_files": [], "factors": {}, "oversized": False,
    }


def assess(files: list[dict], rules: dict, body: str = "", content: Content | None = None) -> dict:
    try:
        return _assess(files, rules, body, content)
    except Exception as exc:  # noqa: BLE001 - 어떤 실패든 high로 낸다
        return undecidable(str(exc))


def _assess(files: list[dict], rules: dict, body: str, content: Content | None) -> dict:
    if not files:
        return undecidable("바뀐 파일이 없다")
    rule_list = rules["rules"]
    reasons = {r["id"]: r.get("reason", r["id"]) for r in rule_list}
    reasons.update({"patch-missing": "patch 없음", "oversized-change": "크기 초과"})
    oversized = is_oversized(files, rules)
    assessed, by_rule, required = [], {}, {}
    for entry in files:
        hits = [r for r in rule_list if rule_matches(r, entry, content)]
        ids = list(dict.fromkeys(r["id"] for r in hits))
        tiers = [r["tier"] for r in hits]
        if entry.get("patch") is None and entry.get("status") != "removed" and not no_content_change(entry):
            ids.append("patch-missing")
            tiers.append("high")
        if tiers:
            tier = strictest(tiers)
        else:
            tier = "low" if any_glob(entry["filename"], rules.get("low_paths", [])) else rules.get("default", "medium")
        assessed.append({"path": entry["filename"], "tier": tier, "rules": ids})
        for rule_id in ids:
            by_rule.setdefault(rule_id, []).append(entry["filename"])
        for rule in hits:
            for task in rule.get("checks", []):
                slot = required.setdefault(task, {"rules": [], "paths": [], "accepted": set()})
                if rule["id"] not in slot["rules"]:
                    slot["rules"].append(rule["id"])
                if entry["filename"] not in slot["paths"]:
                    slot["paths"].append(entry["filename"])
                slot["accepted"].update(rule.get("accepted_profiles", ["default"]))
    tier = strictest(f["tier"] for f in assessed)
    if oversized:
        by_rule["oversized-change"] = []
        tier = strictest([tier, "high"])
    reports = parse_reports(body)
    checks = []
    for task, slot in required.items():
        status, profile = check_status(task, slot["accepted"], reports)
        checks.append({"task": task, "rules": slot["rules"], "paths": slot["paths"], "status": status, "profile": profile})
    read = [f["path"] for f in assessed if RANK[f["tier"]] >= RANK["high"] or (f["tier"] == "medium" and f["rules"])]
    worst = [rid for rid in by_rule if any(r["id"] == rid and r["tier"] == tier for r in rule_list)]
    if tier == "high" and not worst:
        worst = [rid for rid in ("patch-missing", "oversized-change") if rid in by_rule]
    modules = {f["path"].split("/", 1)[0] for f in assessed if "/" in f["path"]}
    return {
        "tier": tier,
        "reason": ", ".join(reasons.get(rid, rid) for rid in worst),
        "files": assessed,
        "rules": by_rule,
        "rule_reasons": {rid: reasons.get(rid, rid) for rid in by_rule},
        "checks": checks,
        "read_files": read,
        "factors": {"files": len(files), "lines": sum(changed_count(f) for f in files), "modules": len(modules)},
        "oversized": oversized,
    }


def load_rules(path: Path) -> dict:
    return json.loads(path.read_text(encoding="utf-8"))


def git(*args: str) -> subprocess.CompletedProcess:
    return subprocess.run(["git", *args], capture_output=True, text=True)


def local(rev: str, rules: dict, body: str) -> dict:
    diff = git("diff", "-M", f"{rev}^", rev)
    if diff.returncode != 0:
        raise SystemExit(f"git diff 실패: {diff.stderr.strip()}")
    files = parse_unified_diff(diff.stdout)

    def content(side: str, path: str) -> str | None:
        ref = f"{rev}^" if side == "base" else rev
        shown = git("show", f"{ref}:{path}")
        return shown.stdout if shown.returncode == 0 else None

    return assess(files, rules, body, content)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    sub = parser.add_subparsers(dest="command", required=True)
    one = sub.add_parser("local", help="커밋 하나의 diff로 계산한다")
    one.add_argument("--rev", required=True)
    one.add_argument("--body-file", type=Path)
    one.add_argument("--rules", type=Path, default=DEFAULT_RULES)
    args = parser.parse_args(argv)
    body = args.body_file.read_text(encoding="utf-8") if args.body_file else ""
    result = local(args.rev, load_rules(args.rules), body)
    print(json.dumps(result, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
