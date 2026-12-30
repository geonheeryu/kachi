#!/usr/bin/env python3
"""허용 목록에 없는 .md, 줄 수 상한을 넘긴 문서, 문장 배치 규칙을 어긴 줄을 막는다.

설정 파일(harness.json의 docs.allowlist가 가리키는 경로):
  {"allowed": ["README.md", "docs/adr/*.md", "docs/**/*.md"], "lineLimits": {"AGENTS.md": 50},
   "proseExempt": ["docs/adr/*.md"]}
  allowed 항목은 정확한 경로 또는 글롭이다. `*`는 `/`를 넘지 않고 `**`는 넘는다.
  proseExempt(선택)는 문장 배치 검사에서 빼는 문서다.

문장 배치 검사(코드 블록 밖):
  - 불렛·문단 안의 인라인 `예:`. 예시는 `  - 예:` 하위 불렛으로 내린다.
  - 문장이 셋 이상인 표 셀. 셀은 정의 한 문장과 구별·범위 한 문장까지다.

ADR 참조 검사:
  - 현행 문서(docs/decisions/와 experiments/ 밖의 .md)의 `ADR NNN` 꼴 번호와 `decisions/NNN-` 꼴 경로, 보관 저장소의 ADR 주소(NNN은 숫자 셋). 소스의 주석은 보지 않는다.

줄표 검사(--staged):
  - 이번 커밋이 문서와 소스에 더한 줄의 줄표(U+2014). 옮기기만 한 줄과 병합 커밋은 보지 않는다.
  - 밖에서 온 글은 보지 않는다. 문서의 코드 블록, 코드 스팬, 큰따옴표 인용과 실험의 입력, 결과 데이터가 해당한다.
  - 소스에 옮긴 밖의 글은 줄표를 `\\u2014`로 적는다.

ADR 목록 검사(docs/decisions/가 있을 때):
  - ADR 번호마다 파일이 하나이고, ADR 목록(docs/decisions/README.md)에 행이 하나 있다.
  - 행의 링크가 이 저장소의 경로면 목록 파일 기준의 상대 경로로 그 파일이 있다.
  - 요약의 대체 표기는 `(ADR NNN으로 대체)`·`(일부 ADR NNN으로 대체)` 꼴이고, 가리키는 ADR에 행이 있다.
  - 대체됐다고 적힌 ADR이 이 저장소에 있으면 그 파일에 `> ADR NNN으로 대체` 줄이 있다.
  - `> 미구현`·`> 현행` 표시 줄이 들여쓰지 않은 정한 꼴이고, 가리키는 경로가 색인에 있다.

  (기본)     추적 중인 .md가 모두 작업 트리의 허용 목록에 있어야 한다. 줄 수는 작업 트리 기준이다.
  --staged   이번 커밋에 추가되거나 이름이 바뀐(A, R) .md는 HEAD의 허용 목록에 있어야 한다.
             허용 목록 확장과 새 파일을 같은 커밋에 넣으면 실패한다. 줄 수는 스테이징된 내용 기준이다.

Usage: python3 scripts/harness/check_docs.py [--staged] [--root DIR] [--config PATH]
exit 0 통과, 1 위반, 2 설정 파일 없음·형식 오류
"""

from __future__ import annotations

import argparse
import json
import posixpath
import re
import subprocess
import sys
from pathlib import Path
from typing import Callable

from _utils import HarnessError, fail, find_project_root, git, git_paths, load_config


def glob_to_regex(pattern: str) -> re.Pattern:
    out = []
    i = 0
    while i < len(pattern):
        ch = pattern[i]
        if pattern.startswith("**/", i):
            out.append("(?:.*/)?")
            i += 3
            continue
        if pattern.startswith("**", i):
            out.append(".*")
            i += 2
            continue
        if ch == "*":
            out.append("[^/]*")
        elif ch == "?":
            out.append("[^/]")
        else:
            out.append(re.escape(ch))
        i += 1
    return re.compile("^" + "".join(out) + "$")


class Allowlist:
    def __init__(self, raw: dict, source: str):
        if not isinstance(raw.get("allowed"), list) or not isinstance(raw.get("lineLimits"), dict):
            raise HarnessError(f"{source}에 allowed(list)와 lineLimits(dict)를 넣으세요")
        self.patterns = [glob_to_regex(p) for p in raw["allowed"]]
        self.line_limits: dict[str, int] = raw["lineLimits"]
        exempt = raw.get("proseExempt", [])
        if not isinstance(exempt, list):
            raise HarnessError(f"{source}의 proseExempt는 list여야 합니다")
        self.prose_exempt = [glob_to_regex(p) for p in exempt]

    def allows(self, rel: str) -> bool:
        return any(p.match(rel) for p in self.patterns)

    def prose_checked(self, rel: str) -> bool:
        return not any(p.match(rel) for p in self.prose_exempt)


SENTENCE_END = re.compile(r"(?<![`\d])\.(?=\s|$)")  # 코드 스팬·소수점이 아닌 마침표
CODE_SPAN = re.compile(r"`[^`]*`")
INLINE_EXAMPLE = re.compile(r"\S.*\s예: ")
EXAMPLE_BULLET = re.compile(r"^(-\s+|\d+\.\s+)?예:")
MAX_CELL_SENTENCES = 2


def prose_line_errors(rel: str, text: str) -> list[str]:
    """코드 블록 밖에서 인라인 `예:`와 문장이 셋 이상인 표 셀을 찾는다."""
    errors = []
    in_code = False
    for no, line in enumerate(text.splitlines(), 1):
        if line.strip().startswith("```"):
            in_code = not in_code
            continue
        if in_code:
            continue
        plain = CODE_SPAN.sub("`c`", line)
        stripped = plain.lstrip()
        if stripped.startswith("|"):
            if any(len(SENTENCE_END.findall(cell)) > MAX_CELL_SENTENCES for cell in plain.split("|")):
                errors.append(f"{rel}:{no} 표 셀에 문장이 셋 이상: 정의 한 문장과 구별·범위 한 문장만 남기세요")
        elif INLINE_EXAMPLE.search(stripped) and not EXAMPLE_BULLET.match(stripped):
            errors.append(f"{rel}:{no} 인라인 `예:`: 다음 줄 `  - 예:` 하위 불렛으로 내리세요")
    return errors


def prose_errors(allow: Allowlist, rels: list[str], read: Callable[[str], str | None]) -> list[str]:
    errors = []
    for rel in rels:
        if not allow.prose_checked(rel):
            continue
        text = read(rel)
        if text is not None:
            errors.extend(prose_line_errors(rel, text))
    return errors


EM_DASH = "\u2014"
EM_DASH_SUFFIXES = ("", ".md", ".kt", ".kts", ".java", ".py", ".sh", ".js", ".yml", ".yaml", ".sql", ".lua", ".properties")
EXPERIMENT_DATA = re.compile(r"^experiments/[^/]+/(?:(?!src/|scripts/)[^/]+/|result[^/]*$)")
SAME_BLOCK = r"\n(?!\s*(?:\n|\||[-*] |\d+\. |#))"  # 다음 줄이 빈 줄, 표의 행, 목록 항목, 제목이 아닐 때
QUOTED = re.compile(rf'"(?:[^"\n]|{SAME_BLOCK})*"|\u201c(?:[^\u201d\n]|{SAME_BLOCK})*\u201d')
HUNK_START = re.compile(r"^@@ -\S+ \+(\d+)")


def adr_reference_errors(rels: list[str], read: Callable[[str], str | None]) -> list[str]:
    """현행 문서가 ADR을 번호나 파일 경로로 가리키는 줄을 찾는다. 결정 기록과 실험 기록은 보지 않는다."""
    errors = []
    for rel in rels:
        if rel.startswith(ADR_REFERENCE_EXEMPT):
            continue
        for no, line in enumerate((read(rel) or "").splitlines(), 1):
            if ADR_REFERENCE.search(line):
                errors.append(f"{rel}:{no} 현행 문서가 ADR을 가리킵니다: 지금의 동작만 적고 참조를 지우세요")
    return errors


def added_line_numbers(patch: str) -> list[int]:
    """`git diff -U0`의 출력에서 더한 줄의 번호를 읽는다."""
    numbers = []
    current = 0
    in_hunk = False
    for line in patch.split("\n"):
        matched = HUNK_START.match(line)
        if matched:
            current = int(matched.group(1))
            in_hunk = True
        elif in_hunk and line.startswith("+"):
            numbers.append(current)
            current += 1
    return numbers


def blank_quotations(text: str) -> str:
    """큰따옴표 인용을 지운다. 인용은 한 문단이나 한 목록 항목 안에서 여러 줄에 걸칠 수 있고, 줄 번호는 그대로 둔다."""
    return QUOTED.sub(lambda matched: "\n" * matched.group().count("\n"), text)


def em_dash_errors(rel: str, text: str, added: list[int], moved: set[str]) -> list[str]:
    """더한 줄에서 줄표를 찾는다. 같은 커밋이 다른 곳에서 지운 줄(moved)은 옮긴 줄이라 뺀다."""
    is_doc = rel.endswith(".md")
    wanted = set(added)
    lines = text.split("\n")
    if is_doc:
        in_code = False
        kept = []
        for line in lines:
            fence = line.strip().startswith("```")
            kept.append("" if fence or in_code else CODE_SPAN.sub("", line))
            in_code = in_code != fence
        plain = blank_quotations("\n".join(kept)).split("\n")
    else:
        plain = lines
    return [
        f"{rel}:{no} 줄표(U+2014): 문장을 나누거나 쉼표, 괄호로 쓰세요"
        for no, (line, shown) in enumerate(zip(lines, plain), 1)
        if no in wanted and EM_DASH in shown and line not in moved
    ]


def git_text(*args: str, cwd: Path) -> str:
    """git의 출력을 읽는다. UTF-8이 아닌 파일이 커밋에 있어도 멈추지 않게 읽을 수 없는 바이트는 대체 문자로 바꾼다."""
    done = subprocess.run(["git", *args], cwd=str(cwd), capture_output=True)
    if done.returncode != 0:
        raise HarnessError(f"git {' '.join(args)} 실패({done.returncode}): {done.stderr.decode('utf-8', 'replace').strip()}")
    return done.stdout.decode("utf-8", "replace")


def staged_em_dash_errors(root: Path) -> list[str]:
    if git("rev-parse", "-q", "--verify", "MERGE_HEAD", cwd=root, check=False).returncode == 0:
        return []  # 병합 커밋에서는 합쳐진 브랜치의 줄이 모두 더한 줄로 보인다
    diff = ("diff", "--cached", "--no-renames", "-U0", "--no-color", "--no-ext-diff")
    moved = {line[1:] for line in git_text(*diff, cwd=root).split("\n") if line.startswith("-") and EM_DASH in line}
    errors = []
    for rel in git_paths("diff", "--cached", "--name-only", "--diff-filter=d", cwd=root):
        if Path(rel).suffix not in EM_DASH_SUFFIXES or EXPERIMENT_DATA.match(rel):
            continue
        patch = git_text(*diff, "--", f":(literal){rel}", cwd=root)
        if EM_DASH in patch:
            errors.extend(em_dash_errors(rel, git_text("show", f":{rel}", cwd=root), added_line_numbers(patch), moved))
    return errors


ADR_DIR = "docs/decisions/"
ADR_LEDGER = ADR_DIR + "README.md"
ADR_REFERENCE = re.compile(r"(?<![A-Za-z0-9])ADR[ -]?\d{3}|(?:decisions|kachi-adr-archive/blob/[^/\s]+)/\d{3}-")
ADR_REFERENCE_EXEMPT = (ADR_DIR, "experiments/")
ADR_FILE = re.compile(r"^docs/decisions/(\d{3})-[^/]+\.md$")
LEDGER_ROW = re.compile(r"^\|\s*\[(\d{3})\.[^\]]*\]\(([^)]+)\)\s*\|(.*)\|\s*$")
LEDGER_SUPERSEDED = re.compile(r"\((?:일부 )?ADR (\d{3})(?:으로|로) 대체\)")
SUPERSEDE_MARK = re.compile(r"^> ADR (\d{3})(?:으로|로) 대체\s*$", re.MULTILINE)
UNIMPLEMENTED_MARK = re.compile(r"^> 미구현\. 이슈 #\d+\. 지금 동작은 `?([^`\s]+)`?\s*$")
CURRENT_MARK = re.compile(r"^> 현행: `?([^`\s]+)`?\s*$")
MARK_START = re.compile(r"^\s*> (?:미구현|현행)")


def adr_mark_errors(adr_paths: list[str], read: Callable[[str], str | None], exists: Callable[[str], bool]) -> list[str]:
    """ADR의 `> 미구현`·`> 현행` 줄이 정한 꼴인지, 가리키는 경로가 있는지 본다. `파일:줄`과 `#절`은 떼고 본다."""
    errors = []
    for rel in adr_paths:
        if not ADR_FILE.match(rel):
            continue
        text = read(rel) or ""
        in_code = False
        for no, line in enumerate(text.splitlines(), 1):
            if line.strip().startswith("```"):
                in_code = not in_code
            if in_code or not MARK_START.match(line):
                continue
            if line != line.lstrip():
                errors.append(f"{rel}:{no} 표시 줄이 들여 쓰여 있습니다: 들여쓰지 않고 문서나 절의 제목 바로 아래에 두세요")
                continue
            matched = UNIMPLEMENTED_MARK.match(line) or CURRENT_MARK.match(line)
            if not matched:
                errors.append(f"{rel}:{no} 표시 줄의 꼴이 다릅니다: `> 미구현. 이슈 #N. 지금 동작은 <경로>` 또는 `> 현행: <경로>`로 쓰세요")
                continue
            target = re.split(r"[:#]", matched.group(1), maxsplit=1)[0].removeprefix("./")
            if not exists(target):
                errors.append(f"{rel}:{no} 표시가 가리키는 {target}이 없습니다: 현행 문서의 경로로 고치세요")
    return errors


def adr_ledger_errors(adr_paths: list[str], read: Callable[[str], str | None]) -> list[str]:
    """ADR 목록(docs/decisions/README.md)과 docs/decisions/의 파일, 대체 줄을 대조한다. ADR 파일이 없는 저장소는 보지 않는다."""
    by_number: dict[str, list[str]] = {}
    for rel in adr_paths:
        matched = ADR_FILE.match(rel)
        if matched:
            by_number.setdefault(matched.group(1), []).append(rel)
    if not by_number:
        return []
    files = {number: rels[0] for number, rels in by_number.items()}
    ledger = read(ADR_LEDGER)
    if ledger is None:
        return [f"{ADR_LEDGER}가 없습니다: ADR 목록을 {ADR_LEDGER}에 두세요"]
    errors = [f"ADR {number}의 파일이 둘 이상입니다({', '.join(sorted(rels))}): 번호를 하나만 쓰세요" for number, rels in sorted(by_number.items()) if len(rels) > 1]
    rows: dict[str, tuple[str, str]] = {}
    for no, line in enumerate(ledger.splitlines(), 1):
        matched = LEDGER_ROW.match(line)
        if not matched:
            continue
        number, link, summary = matched.groups()
        if number in rows:
            errors.append(f"{ADR_LEDGER}:{no} ADR {number}의 행이 둘입니다: 하나만 남기세요")
            continue
        rows[number] = (link, summary)
        if not link.startswith(("http://", "https://")):
            target = posixpath.normpath(posixpath.join(ADR_DIR, link))
            if target not in adr_paths:
                errors.append(f"{ADR_LEDGER}:{no} ADR {number}의 링크 {link}에 파일이 없습니다: 파일 이름이나 보관 저장소 URL로 고치세요")
    for number, rel in sorted(files.items()):
        if number not in rows:
            errors.append(f"{ADR_LEDGER}에 ADR {number}의 행이 없습니다: ADR 목록에 {rel}의 행을 더하세요")
    for number, (link, summary) in sorted(rows.items()):
        successors = LEDGER_SUPERSEDED.findall(summary)
        if not successors and "대체)" in summary:
            errors.append(f"{ADR_LEDGER} ADR {number}의 요약 끝 대체 표기가 정한 꼴이 아닙니다: `(ADR NNN으로 대체)` 또는 `(일부 ADR NNN으로 대체)`로 쓰세요")
        for successor in successors:
            if successor not in rows:
                errors.append(f"{ADR_LEDGER} ADR {number}의 요약이 가리키는 ADR {successor}의 행이 없습니다: 번호를 고치세요")
        rel = files.get(number)
        if not successors or rel is None:
            continue
        text = read(rel) or ""
        marked = set(SUPERSEDE_MARK.findall(text))
        for successor in successors:
            if successor not in marked:
                errors.append(f"{rel}에 `> ADR {successor}으로 대체` 줄이 없습니다: 대체된 범위의 제목 아래에 더하세요")
    return errors


def line_count(text: str) -> int:
    if text == "":
        return 0
    count = text.count("\n")
    return count if text.endswith("\n") else count + 1


def parse_allowlist(text: str, source: str) -> Allowlist:
    try:
        return Allowlist(json.loads(text), source)
    except json.JSONDecodeError as exc:
        raise HarnessError(f"{source}의 JSON 오류를 고치세요: {exc}") from exc


def read_working(root: Path, rel: str) -> Allowlist:
    path = root / rel
    if not path.exists():
        raise HarnessError(f"허용 목록 파일을 만드세요: {rel}")
    return parse_allowlist(path.read_text(), rel)


def read_head(root: Path, rel: str) -> Allowlist | None:
    result = git("show", f"HEAD:{rel}", cwd=root, check=False)
    if result.returncode != 0:
        return None
    return parse_allowlist(result.stdout, f"HEAD:{rel}")


def staged_new_docs(root: Path) -> list[str]:
    """이번 커밋에 새로 생기는 .md. 이름을 바꾼 파일은 새 경로가 든다."""
    added = git_paths("diff", "--cached", "--name-only", "--diff-filter=A", cwd=root)
    return [rel for rel in added if rel.endswith(".md")]


def line_limit_errors(allow: Allowlist, read: Callable[[str], str | None]) -> list[str]:
    """lineLimits의 문서마다 read로 본문을 읽어 상한을 넘긴 것을 모은다. read가 None을 주면 건너뛴다."""
    errors = []
    for rel, limit in allow.line_limits.items():
        text = read(rel)
        if text is None:
            continue
        n = line_count(text)
        if n > limit:
            errors.append(f"{rel} {n}줄 (상한 {limit}): 다른 줄을 지워 상한 안으로 줄이세요")
    return errors


def tracked_exists(root: Path) -> Callable[[str], bool]:
    """색인에 있고 작업 트리에서 지우지 않은 파일이나 그 상위 디렉터리인지 본다. 커밋하지 않는 경로(`prompt.md`)와 색인에 없는 파일은 거짓이다."""
    deleted = set(git_paths("ls-files", "--deleted", cwd=root))
    files = set(git_paths("ls-files", cwd=root)) - deleted
    dirs = {parent.as_posix() for rel in files for parent in Path(rel).parents}
    return lambda rel: rel.rstrip("/") in files or rel.rstrip("/") in dirs


def check_default(root: Path, config_rel: str) -> list[str]:
    allow = read_working(root, config_rel)
    errors = []
    deleted = set(git_paths("diff", "--name-only", "--diff-filter=D", "HEAD", "--", "*.md", cwd=root))
    tracked = [rel for rel in git_paths("ls-files", "--", "*.md", cwd=root) if rel not in deleted]  # 작업 트리에서 지운 파일은 다음 커밋에서 빠진다
    for rel in tracked:
        if not allow.allows(rel):
            errors.append(f"허용 목록에 없는 문서 {rel}: 기존 문서에 합치거나, 사용자 승인 뒤 {config_rel}만 먼저 커밋하세요")

    def read_working_tree(rel: str) -> str | None:
        path = root / rel
        return path.read_text() if path.exists() else None

    adr_paths = [rel for rel in git_paths("ls-files", "--others", "--cached", "--exclude-standard", "--", ADR_DIR, cwd=root) if (root / rel).exists()]
    return (
        errors
        + line_limit_errors(allow, read_working_tree)
        + prose_errors(allow, tracked, read_working_tree)
        + adr_reference_errors(tracked, read_working_tree)
        + adr_ledger_errors(adr_paths, read_working_tree)
        + adr_mark_errors(adr_paths, read_working_tree, tracked_exists(root))
    )


def check_staged(root: Path, config_rel: str) -> list[str]:
    allow = read_head(root, config_rel) or read_working(root, config_rel)
    errors = []
    for rel in staged_new_docs(root):
        if not allow.allows(rel):
            errors.append(f"HEAD 허용 목록에 없는 새 문서 {rel}: 기존 문서에 합치거나, 사용자 승인 뒤 {config_rel}만 먼저 커밋하세요")
    staged = set(git_paths("diff", "--cached", "--name-only", cwd=root))

    def read_index(rel: str) -> str | None:
        if rel not in staged:
            return None
        shown = git("show", f":{rel}", cwd=root, check=False)
        return shown.stdout if shown.returncode == 0 else None

    staged_docs = sorted(rel for rel in staged if rel.endswith(".md"))

    def read_index_any(rel: str) -> str | None:
        shown = git("show", f":{rel}", cwd=root, check=False)
        return shown.stdout if shown.returncode == 0 else None

    ledger = []
    if any(rel.startswith(ADR_DIR) for rel in staged):
        adr_paths = git_paths("ls-files", "--", ADR_DIR, cwd=root)
        ledger = adr_ledger_errors(adr_paths, read_index_any) + adr_mark_errors(adr_paths, read_index_any, tracked_exists(root))
    return errors + line_limit_errors(allow, read_index) + prose_errors(allow, staged_docs, read_index) + adr_reference_errors(staged_docs, read_index) + staged_em_dash_errors(root) + ledger


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--staged", action="store_true")
    parser.add_argument("--root", type=Path)
    parser.add_argument("--config", help="허용 목록 파일 경로(루트 기준). 기본은 harness.json docs.allowlist")
    args = parser.parse_args()
    try:
        root = (args.root or find_project_root()).resolve()
        config_rel = args.config or load_config(root)["docs"]["allowlist"]
        errors = check_staged(root, config_rel) if args.staged else check_default(root, config_rel)
    except HarnessError as exc:
        fail(str(exc), 2)
        return
    if errors:
        print("\n\n".join(errors), file=sys.stderr)
        sys.exit(1)
    print("check_docs ok" + (" (--staged)" if args.staged else ""))


if __name__ == "__main__":
    main()
