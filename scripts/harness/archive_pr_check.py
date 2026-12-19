#!/usr/bin/env python3
"""보관 저장소의 PR이 kachi ADR의 이관 사본인지 대조한다. 이 스크립트는 병합하지 않는다.

자동 병합 대상은 아래를 모두 채운 PR이다. 하나라도 빠지면 대조하지 않고 사람이 병합한다.
  - 보관 저장소의 브랜치에서 저장소 소유자가 연 PR이고, 이벤트를 일으킨 계정(--sender)도 소유자다.
  - 열려 있고, draft가 아니고, base가 기본 브랜치다.
  - 바뀐 파일이 모두 루트의 `NNN-*.md` 추가다.

대상 PR의 파일마다 아래를 본다. 하나라도 어기면 위반이다.
  - 제목 줄, 빈 줄, 보관 안내 줄, 빈 줄 순서로 시작한다. 안내 줄은 NOTE_FORMAT 꼴이다.
    예: `> 보관 기록. 2026-12-19 kachi 61f7347에서 이관(PR #65). 지금 유효한지는 kachi의 ADR 목록에서 확인한다.`
  - 안내 줄의 PR은 kachi 저장소의 브랜치에서 소유자가 연 PR이고, 병합하지 않고 닫히지 않았고, `docs/decisions/<파일 이름>`을 지운다.
  - 안내 줄의 커밋은 kachi main에 있거나 그 PR의 커밋이다. 그 커밋의 `docs/decisions/<파일 이름>`은 보관 파일에서
    안내 줄과 그 뒤 빈 줄을 뺀 것과 같다.
  - 그 커밋의 파일은 안내 줄의 PR이 지우는 판과 같다. 병합된 PR은 병합 커밋의 첫 부모, 열린 PR은 base 브랜치와 head의 merge-base에 있는 판이다.
  - kachi main에 그 파일이 남아 있으면 그 커밋의 파일과 같다.
  - 이관 조건 1, 2: 그 파일에 `> 미구현` 표시가 없고, kachi에 `adr:NNN` 레이블의 열린 이슈가 없다.
  - 보관 저장소의 기본 브랜치에 같은 번호의 파일이 없다. --apply면 결과를 내기 직전에 기본 브랜치의 파일 목록을 다시 읽어 한 번 더 본다.
    같은 번호를 다른 파일 이름으로 더하는 보관 PR 둘이 함께 대조를 마치고 둘 다 병합되는 일을 줄인다.

PR과 파일은 API로 읽어 데이터로만 다룬다. 파일은 대조를 시작할 때 읽은 head SHA에서 읽는다.
--apply면 결과를 워크플로 계정의 코멘트 하나에 쓰고, 다시 돌 때마다 그 코멘트를 고친다. GITHUB_OUTPUT이 있으면 outcome(pass, fail,
skip, error)과 대조한 head SHA를 쓴다. 병합하는 쪽은 outcome이 pass일 때만 그 SHA를 병합 요청의 sha로 넘겨, 대조 뒤 push된 커밋이
병합되지 않게 한다.

Usage: python3 scripts/harness/archive_pr_check.py --pr N [--repo O/R] [--kachi O/R] [--sender LOGIN] [--apply]
exit 0 대조 통과, 1 위반이나 코멘트 실패, 2 PR이나 kachi를 조회하지 못함, 3 자동 병합 대상 아님(--apply면 0)
"""
from __future__ import annotations

import argparse
import json
import re
import subprocess
import sys
from dataclasses import dataclass
from datetime import date
from typing import Callable, Protocol
from urllib.parse import quote

import adr_gate
import pr_review

MARKER = "<!-- archive-pr-check -->"
ARCHIVE_REPO = "geonheeryu/kachi-adr-archive"
KACHI_REPO = "geonheeryu/kachi"
KACHI_MAIN = "main"
DECISIONS = "docs/decisions/"
OWNER = "OWNER"
HEAD_SHA = re.compile(r"^[0-9a-f]{40}$")
ARCHIVE_NAME = re.compile(r"^(\d{3})-[^/]+\.md$")
NOTE = re.compile(r"^> 보관 기록\. (\d{4}-\d{2}-\d{2}) kachi ([0-9a-f]{7,40})에서 이관\(PR #(\d+)\)\. 지금 유효한지는 kachi의 ADR 목록에서 확인한다\.$")
NOTE_FORMAT = "> 보관 기록. YYYY-MM-DD kachi <커밋>에서 이관(PR #<번호>). 지금 유효한지는 kachi의 ADR 목록에서 확인한다."
COMPARE_FILES_MAX = 300  # compare API가 돌려주는 파일 수의 상한
COMMENT_LINES_MAX = 30
PASS, FAIL, SKIP, ERROR = "pass", "fail", "skip", "error"


class NotFound(Exception):
    """API가 404로 답했다."""


def api(path: str, *args: str, raw: bool = False) -> str:
    """gh api를 부른다. 404는 NotFound, 그 밖의 실패는 RuntimeError다. 파일 내용은 raw로 받아 바이트를 UTF-8로 읽는다."""
    headers = ["-H", "Accept: application/vnd.github.raw"] if raw else []
    done = subprocess.run(["gh", "api", path, *headers, *args], capture_output=True)
    if done.returncode != 0:
        error = done.stderr.decode("utf-8", "replace").strip()
        if "HTTP 404" in error:
            raise NotFound(path)
        raise RuntimeError(f"gh api {path} 실패: {error}")
    return done.stdout.decode("utf-8", "replace")


def api_lines(path: str, jq: str) -> list:
    out = api(path, "--paginate", "--jq", jq)
    # splitlines는 U+2028 같은 글자에서도 줄을 나눠 JSON을 깨뜨린다. 줄바꿈으로만 나눈다.
    return [json.loads(line) for line in out.split("\n") if line.strip()]


class Kachi(Protocol):
    repo: str

    def pull(self, number: int) -> dict | None: ...
    def pull_files(self, number: int) -> list[dict]: ...
    def pull_commits(self, number: int) -> list[str]: ...
    def resolve(self, ref: str) -> str | None: ...
    def on_main(self, sha: str) -> bool: ...
    def deleted_ref(self, pull: dict) -> str | None: ...
    def file_at(self, ref: str, path: str) -> str | None: ...
    def open_issues(self, number: str) -> list[dict]: ...


class GitHubKachi:
    """kachi 저장소를 API로 읽는다."""

    def __init__(self, repo: str):
        self.repo = repo

    def pull(self, number: int) -> dict | None:
        try:
            return json.loads(api(f"repos/{self.repo}/pulls/{number}"))
        except NotFound:
            return None

    def pull_files(self, number: int) -> list[dict]:
        return api_lines(f"repos/{self.repo}/pulls/{number}/files?per_page=100", ".[] | {filename, status} | @json")

    def pull_commits(self, number: int) -> list[str]:
        return api_lines(f"repos/{self.repo}/pulls/{number}/commits?per_page=100", ".[] | .sha | @json")

    def resolve(self, ref: str) -> str | None:
        """줄인 SHA를 전체 SHA로 바꾼다. 이 API는 fork에만 있는 커밋도 돌려주므로 출처는 on_main과 pull_commits로 따로 본다."""
        try:
            sha = json.loads(api(f"repos/{self.repo}/commits/{ref}")).get("sha") or ""
        except NotFound:
            return None
        except RuntimeError as exc:
            if "HTTP 422" in str(exc):  # 줄인 SHA가 여러 커밋에 맞는다
                return None
            raise
        return sha if sha.startswith(ref) else None

    def on_main(self, sha: str) -> bool:
        try:
            status = json.loads(api(f"repos/{self.repo}/compare/{sha}...{KACHI_MAIN}")).get("status")
        except NotFound:
            return False
        return status in ("ahead", "identical")

    def deleted_ref(self, pull: dict) -> str | None:
        """PR이 지우는 판이 있는 커밋. 병합된 PR은 병합 커밋의 첫 부모(병합 직전의 base)이고, 열린 PR은 base 브랜치 끝과 head의 merge-base다.

        PR의 base.sha는 base 브랜치가 움직인 뒤에도 옛 값일 수 있어 쓰지 않는다.
        """
        try:
            if pull.get("merged_at"):
                parents = json.loads(api(f"repos/{self.repo}/commits/{pull['merge_commit_sha']}")).get("parents") or []
                return parents[0]["sha"] if parents else None
            compared = json.loads(api(f"repos/{self.repo}/compare/{quote(pull['base']['ref'], safe='')}...{pull['head']['sha']}"))
            return (compared.get("merge_base_commit") or {}).get("sha")
        except NotFound:
            return None

    def file_at(self, ref: str, path: str) -> str | None:
        try:
            return api(f"repos/{self.repo}/contents/{quote(path)}?ref={quote(ref, safe='')}", raw=True)
        except NotFound:
            return None

    def open_issues(self, number: str) -> list[dict]:
        return adr_gate.open_issues(self.repo, number)


@dataclass
class Archive:
    """보관 저장소 PR의 대조 재료. files는 대조한 head SHA 기준의 바뀐 파일이다."""

    pr: dict
    files: list[dict]
    read: Callable[[str], str | None]
    archived: list[str]
    relist: Callable[[], list[str]]


def eligibility(pr: dict, files: list[dict], sender: str | None) -> list[str]:
    """자동 병합 대상이 아닌 까닭. 비었으면 대상이다."""
    base_repo = pr["base"]["repo"]
    owner = base_repo["owner"]["login"]
    head_repo = (pr.get("head") or {}).get("repo") or {}
    reasons = []
    if head_repo.get("full_name") != base_repo["full_name"]:
        reasons.append("보관 저장소의 브랜치에서 연 PR이 아니다")
    if (pr.get("user") or {}).get("login") != owner or pr.get("author_association") != OWNER:
        reasons.append("저장소 소유자가 연 PR이 아니다")
    if sender is not None and sender != owner:
        reasons.append("이벤트를 일으킨 계정이 저장소 소유자가 아니다")
    if pr.get("state") != "open":
        reasons.append("열린 PR이 아니다")
    if pr.get("draft"):
        reasons.append("draft PR이다")
    if pr["base"]["ref"] != base_repo["default_branch"]:
        reasons.append(f"base가 기본 브랜치 `{base_repo['default_branch']}`가 아니다")
    if not files:
        reasons.append("바뀐 파일이 없다")
    if len(files) >= COMPARE_FILES_MAX:
        reasons.append(f"바뀐 파일이 {COMPARE_FILES_MAX}개 이상이라 모두 읽지 못한다")
    reasons += [f"`{f['filename']}` {f['status']}: 루트 `NNN-*.md` 추가가 아니다" for f in files if f["status"] != "added" or not ARCHIVE_NAME.match(f["filename"])]
    return reasons


def split_note(text: str) -> tuple[re.Match[str] | None, str]:
    """보관 파일에서 안내 줄을 찾고, 안내 줄과 그 뒤 빈 줄을 뺀 본문을 돌려준다. 꼴이 다르면 (None, "")."""
    lines = text.split("\n")
    if len(lines) < 4 or not lines[0].startswith("# ") or lines[1] or lines[3]:
        return None, ""
    matched = NOTE.match(lines[2])
    return matched, "\n".join(lines[:2] + lines[4:]) if matched else ""


def first_difference(a: str, b: str) -> int:
    left, right = a.split("\n"), b.split("\n")
    for no, (x, y) in enumerate(zip(left, right), 1):
        if x != y:
            return no
    return min(len(left), len(right)) + 1


def pull_errors(name: str, number: int, kachi: Kachi) -> tuple[list[str], dict | None]:
    pull = kachi.pull(number)
    if pull is None:
        return [f"{name}: 안내 줄의 kachi PR #{number}이 없다"], None
    owner = kachi.repo.split("/")[0]
    errors = []
    head_repo = (pull.get("head") or {}).get("repo") or {}
    if head_repo.get("full_name") != kachi.repo:
        errors.append(f"{name}: kachi PR #{number}이 kachi 저장소의 브랜치에서 연 PR이 아니다")
    if (pull.get("user") or {}).get("login") != owner or pull.get("author_association") != OWNER:
        errors.append(f"{name}: kachi PR #{number}을 kachi 소유자가 열지 않았다")
    if pull.get("state") == "closed" and not pull.get("merged_at"):
        errors.append(f"{name}: kachi PR #{number}이 병합되지 않고 닫혔다")
    path = DECISIONS + name
    if not any(f["filename"] == path and f["status"] == "removed" for f in kachi.pull_files(number)):
        errors.append(f"{name}: kachi PR #{number}이 `{path}`를 지우지 않는다")
    return errors, pull


def deleted_errors(name: str, number: int, pull: dict, path: str, original: str, kachi: Kachi) -> list[str]:
    """보관 사본이 이관 PR이 지우는 판인지 본다. 그 판이 있는 커밋은 GitHubKachi.deleted_ref가 정한다.

    안내 줄의 커밋이 main 이력이나 PR의 아무 커밋이어도 출처는 맞는다. 이 대조가 없으면 이관 전의 옛 판(`> 미구현` 표시가 붙기 전의 판 등)이 통과한다.
    """
    found = kachi.deleted_ref(pull)
    deleted = kachi.file_at(found, path) if found else None
    if deleted is None:
        return [f"{name}: kachi PR #{number}이 지우는 `{path}`의 판을 찾지 못했다"]
    if deleted != original:
        return [f"{name}: 안내 줄의 커밋의 `{path}`가 kachi PR #{number}이 지우는 판(`{found[:7]}`)과 다르다. 지우는 판에서 다시 이관한다"]
    return []


def same_number_errors(name: str, archived: list[str]) -> list[str]:
    number = name[:3]
    return [f"{name}: 보관 저장소에 같은 번호의 파일 `{other}`이 있다" for other in archived if ARCHIVE_NAME.match(other) and other[:3] == number]


def file_errors(name: str, text: str, kachi: Kachi, archived: list[str]) -> list[str]:
    number = ARCHIVE_NAME.match(name).group(1)
    path = DECISIONS + name
    errors = same_number_errors(name, archived)
    note, source = split_note(text)
    if note is None:
        return errors + [f"{name}: 제목 줄, 빈 줄, 보관 안내 줄, 빈 줄 순서로 시작하지 않는다. 안내 줄은 `{NOTE_FORMAT}` 꼴이다"]
    try:
        date.fromisoformat(note.group(1))
    except ValueError:
        errors.append(f"{name}: 안내 줄의 날짜 `{note.group(1)}`가 날짜가 아니다")
    commit, pull_number = note.group(2), int(note.group(3))
    found, pull = pull_errors(name, pull_number, kachi)
    errors += found
    sha = kachi.resolve(commit)
    if sha is None:
        return errors + [f"{name}: 안내 줄의 커밋 `{commit}`을 kachi에서 하나로 찾지 못했다"]
    if not (kachi.on_main(sha) or (pull is not None and sha in kachi.pull_commits(pull_number))):
        return errors + [f"{name}: 커밋 `{commit}`이 kachi main에도 PR #{pull_number}에도 없다"]
    original = kachi.file_at(sha, path)
    if original is None:
        return errors + [f"{name}: kachi `{commit}`에 `{path}`가 없다"]
    if original != source:
        errors.append(f"{name}: 안내 줄과 빈 줄을 빼면 kachi `{commit}`의 `{path}`와 같아야 한다. 안내 줄을 뺀 본문의 {first_difference(original, source)}번째 줄부터 다르다")
    if pull is not None:
        errors += deleted_errors(name, pull_number, pull, path, original, kachi)
    errors += [f"{name}: 이관 조건 1. kachi `{commit}`의 `{path}`:{no}에 `> 미구현` 표시가 있다" for no in adr_gate.unimplemented_lines(original)]
    on_main = kachi.file_at(KACHI_MAIN, path)
    if on_main is not None and on_main != original:
        errors.append(f"{name}: kachi main의 `{path}`가 `{commit}`의 파일과 다르다. 최신 커밋에서 다시 이관한다")
    errors += [f"{name}: 이관 조건 2. kachi에 열린 이슈 #{issue['number']}(adr:{number})가 있다" for issue in kachi.open_issues(number)]
    return errors


def evaluate(archive: Archive, kachi: Kachi, sender: str | None) -> tuple[str, list[str]]:
    reasons = eligibility(archive.pr, archive.files, sender)
    if reasons:
        return SKIP, reasons
    errors = []
    for f in archive.files:
        text = archive.read(f["filename"])
        if text is None:
            errors.append(f"{f['filename']}: head에서 파일을 읽지 못했다")
            continue
        errors += file_errors(f["filename"], text, kachi, archive.archived)
    return (FAIL if errors else PASS), errors


def render(outcome: str, lines: list[str], head: str | None) -> str:
    title = {
        PASS: "통과. 워크플로가 이 head를 스쿼시 병합한다. 병합하지 못하면 job이 실패한다",
        FAIL: "위반. 병합하지 않는다",
        SKIP: "자동 병합 대상이 아니다. 저장소 소유자가 병합한다",
        ERROR: "확인하지 못했다. 병합하지 않는다",
    }[outcome]
    body = [f"{MARKER}", f"**보관 PR 대조: {title}** · head `{head or '?'}`"]
    if lines:
        body.append("")
    body += [f"- {line}" for line in lines[:COMMENT_LINES_MAX]]
    if len(lines) > COMMENT_LINES_MAX:
        body.append(f"- 그 밖에 {len(lines) - COMMENT_LINES_MAX}건")
    body += ["", "대조 규칙은 kachi `scripts/harness/archive_pr_check.py`에 있다. 이 코멘트는 PR 이벤트마다 kachi `main`의 검사기로 다시 계산한다."]
    return "\n".join(body) + "\n"


def find_own_comment(comments: list[dict]) -> dict | None:
    """워크플로 계정이 쓴 대조 코멘트. 다른 계정이 marker를 흉내 낸 코멘트는 무시한다."""
    for comment in reversed(comments):
        if (comment.get("user") or {}).get("login") == pr_review.BOT_LOGIN and (comment.get("body") or "").startswith(MARKER):
            return comment
    return None


def write_comment(repo: str, number: int, text: str) -> None:
    own = find_own_comment(pr_review.issue_comments(repo, number))
    payload = json.dumps({"body": text})
    if own:
        pr_review.gh(f"repos/{repo}/issues/comments/{own['id']}", "-X", "PATCH", "--input", "-", stdin=payload)
    else:
        pr_review.gh(f"repos/{repo}/issues/{number}/comments", "-X", "POST", "--input", "-", stdin=payload)


def fetch_archive(repo: str, number: int) -> Archive:
    pr = json.loads(api(f"repos/{repo}/pulls/{number}"))
    head = pr["head"]["sha"]
    compared = json.loads(api(f"repos/{repo}/compare/{quote(pr['base']['ref'], safe='')}...{head}"))
    files = [{"filename": f["filename"], "status": f["status"]} for f in compared.get("files") or []]
    default = pr["base"]["repo"]["default_branch"]

    def relist() -> list[str]:
        return [item["name"] for item in json.loads(api(f"repos/{repo}/contents?ref={quote(default, safe='')}")) if item.get("type") == "file"]

    def read(path: str) -> str | None:
        try:
            return api(f"repos/{repo}/contents/{quote(path)}?ref={head}", raw=True)
        except NotFound:
            return None

    return Archive(pr, files, read, relist(), relist)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--pr", type=int, required=True)
    parser.add_argument("--repo", default=ARCHIVE_REPO)
    parser.add_argument("--kachi", default=KACHI_REPO)
    parser.add_argument("--sender", help="이벤트를 일으킨 계정. 워크플로가 넘긴다")
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args(argv)
    head = None
    try:
        archive = fetch_archive(args.repo, args.pr)
        head = archive.pr["head"]["sha"]
        outcome, lines = evaluate(archive, GitHubKachi(args.kachi), args.sender)
        if args.apply and outcome == PASS:
            # 대조하는 동안 다른 보관 PR이 같은 번호 파일을 병합했을 수 있다. 병합 step으로 넘기기 직전에 다시 본다.
            archived = archive.relist()
            lines = [line for f in archive.files for line in same_number_errors(f["filename"], archived)]
            outcome = FAIL if lines else PASS
    except (RuntimeError, NotFound, ValueError, KeyError, TypeError, AttributeError, OSError) as exc:
        print(f"확인하지 못했다: {exc}", file=sys.stderr)
        if args.apply:
            # 앞 이벤트의 코멘트가 지금 head의 결과로 읽히지 않게 고쳐 둔다. 이것도 실패하면 job 실패로만 남는다.
            pr_review.set_output("outcome", ERROR)
            try:
                write_comment(args.repo, args.pr, render(ERROR, [str(exc)], head))
            except (RuntimeError, ValueError, OSError):
                pass
        return 2
    if not args.apply:
        print(render(outcome, lines, head), end="")
        return {PASS: 0, FAIL: 1, SKIP: 3}[outcome]
    if not isinstance(head, str) or not HEAD_SHA.match(head):
        print(f"head SHA의 꼴이 다르다: {head}", file=sys.stderr)
        pr_review.set_output("outcome", ERROR)
        return 2
    text = render(outcome, lines, head)
    try:
        write_comment(args.repo, args.pr, text)
    except (RuntimeError, ValueError, OSError) as exc:
        # 까닭을 남기지 못한 채 병합되지 않게 병합 step으로 넘기지 않는다.
        print(f"코멘트를 쓰지 못했다: {exc}", file=sys.stderr)
        pr_review.set_output("outcome", ERROR)
        return 1
    pr_review.set_output("outcome", outcome)
    pr_review.set_output("head", head)
    print(text, end="")
    return 1 if outcome == FAIL else 0


if __name__ == "__main__":
    sys.exit(main())
