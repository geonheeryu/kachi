#!/usr/bin/env python3
"""ADR 하나가 보관 저장소로 옮길 조건(docs/README.md의 ADR 규칙) 가운데 기계로 볼 수 있는 셋을 확인한다.

  조건 1  그 ADR에 `> 미구현` 표시가 없다.
  조건 2  `adr:NNN` 레이블의 열린 이슈가 없다.
  조건 4  이 저장소의 추적 파일 가운데 그 ADR을 파일 경로(`decisions/NNN-`, 상대 링크 `](NNN-`·`](./NNN-`)로 가리키는 곳이
          없다. ADR 자신, URL 안의 경로(보관 저장소 링크), 하네스 테스트의 픽스처(scripts/harness/tests/)는 빼고,
          ADR 목록(docs/decisions/README.md)의 상대 링크는 센다. 이관 PR은 목록 링크를 보관 URL로 바꾼 뒤, 파일을 지우기
          전에 이 스크립트를 돌린다.

조건 3(결정마다 현행 문서의 자리)은 1단의 지침 리뷰가 이관 PR 본문의 표로 본다.

Usage: python3 scripts/harness/adr_gate.py NNN [--repo O/R]
exit 0 세 조건 통과, 1 위반 있음, 2 ADR 파일이 없거나 이슈를 조회하지 못함
"""
from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path
from typing import Callable

from _utils import HarnessError, git, git_paths

ROOT = Path(__file__).resolve().parents[2]
UNIMPLEMENTED = re.compile(r"^\s*> 미구현")
FIXTURES = "scripts/harness/tests/"
URL = re.compile(r"https?://[^\s)]+")


def adr_file(root: Path, number: str) -> str | None:
    found = [rel for rel in git_paths("ls-files", "--", "docs/decisions/", cwd=root) if Path(rel).name.startswith(f"{number}-")]
    return found[0] if len(found) == 1 else None


def unimplemented_lines(text: str) -> list[int]:
    """코드 블록 밖의 `> 미구현` 줄. 들여 쓴 줄도 센다."""
    found = []
    in_code = False
    for no, line in enumerate(text.splitlines(), 1):
        if line.strip().startswith("```"):
            in_code = not in_code
        elif not in_code and UNIMPLEMENTED.match(line):
            found.append(no)
    return found


def reference(number: str) -> re.Pattern[str]:
    """다른 곳에서는 `decisions/NNN-`, ADR끼리와 ADR 목록에서는 상대 링크 `](NNN-`나 `](./NNN-`로 가리킨다."""
    return re.compile(rf"decisions/{number}-|\]\((\./)?{number}-")  # git grep -E(POSIX ERE)도 같은 식을 쓴다


def path_references(root: Path, number: str, own: str, commit: str | None = None) -> list[str]:
    """그 ADR을 경로로 가리키는 추적 파일의 `경로:줄`. commit이 없으면 작업 트리에서 찾는다. git grep은 추적 파일만 본다.

    -z로 받아 경로를 바꾸지 않고 읽는다. 한글 경로는 -z 없이 받으면 "\\355..." 꼴로 바뀐다.
    """
    pattern = reference(number)
    result = git("grep", "-z", "-n", "-I", "--full-name", "-E", pattern.pattern, *([commit] if commit else []), "--", ".", f":(exclude){FIXTURES}", cwd=root, check=False)
    if result.returncode not in (0, 1):
        raise RuntimeError(result.stderr.strip())
    prefix = f"{commit}:" if commit else ""  # 커밋에서 찾으면 git grep이 경로 앞에 붙인다
    found = []
    for line in result.stdout.splitlines():
        parts = line.removeprefix(prefix).split("\0", 2)
        if len(parts) != 3 or parts[0] == own:
            continue
        # 보관 저장소 URL 안의 경로는 이관한 뒤의 목록 행이라 세지 않는다.
        if pattern.search(URL.sub("", parts[2])):
            found.append(f"{parts[0]}:{parts[1]}")
    return found


def open_issues(repo: str, number: str) -> list[dict]:
    import github_api

    out = github_api.gh(f"repos/{repo}/issues?labels=adr:{number}&state=open&per_page=100", "--paginate", "--jq", ".[] | {number, title, pull_request} | @json")
    issues = [json.loads(line) for line in out.split("\n") if line.strip()]
    return [issue for issue in issues if not issue.get("pull_request")]


def check(root: Path, number: str, fetch_issues: Callable[[str], list[dict]]) -> tuple[list[str], str | None]:
    own = adr_file(root, number)
    if own is None:
        return [], None
    violations = []
    text = (root / own).read_text(encoding="utf-8")
    violations += [f"조건 1: {own}:{no} `> 미구현` 표시가 남아 있다" for no in unimplemented_lines(text)]
    violations += [f"조건 2: 열린 이슈 #{issue['number']} {issue['title']}" for issue in fetch_issues(number)]
    violations += [f"조건 4: {line}" for line in path_references(root, number, own)]
    return violations, own


def default_repo(root: Path) -> str:
    url = git("remote", "get-url", "origin", cwd=root).stdout.strip()
    matched = re.search(r"github\.com[:/](.+?)(?:\.git)?$", url)
    if not matched:
        raise RuntimeError(f"origin이 GitHub 저장소가 아니다: {url}")
    return matched.group(1)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("number")
    parser.add_argument("--repo")
    args = parser.parse_args(argv)
    if not re.fullmatch(r"\d{3}", args.number):
        parser.error("ADR 번호는 세 자리다. 예: 011")
    try:
        repo = args.repo or default_repo(ROOT)
        violations, own = check(ROOT, args.number, lambda number: open_issues(repo, number))
    except (RuntimeError, HarnessError, OSError) as exc:
        print(f"확인하지 못했다: {exc}", file=sys.stderr)
        return 2
    if own is None:
        print(f"docs/decisions/에 ADR {args.number} 파일이 없거나 둘 이상이다", file=sys.stderr)
        return 2
    for line in violations:
        print(line)
    if violations:
        return 1
    print(f"ADR {args.number}: 조건 1, 2, 4 통과. 조건 3은 1단의 지침 리뷰가 이관 PR 본문의 표로 본다")
    return 0


if __name__ == "__main__":
    sys.exit(main())
