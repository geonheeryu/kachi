#!/usr/bin/env python3
"""단계 PR을 부모 이슈의 스펙 코멘트와 대조한다. 읽기만 하고 GitHub에 쓰지 않는다.

이슈 줄은 `Refs`나 GitHub이 이슈를 닫는 낱말(`Closes`, `Fixes`, `Resolves`와 그 변형)과 `#N`으로 시작하는 줄이다. 대소문자, 앞의 불렛, 뒤의 콜론을 가리지 않는다.
대상은 본문의 이슈 줄이 kind:parent 이슈를 가리키거나 스펙 코멘트의 URL을 가진 PR이다. 보는 것은 아래와 같다.
  - 이슈 줄과 스펙 코멘트의 URL이 하나씩이고, 이슈 줄은 `Refs #N`이나 `Closes #N`으로 시작한다.
  - 이슈 줄이 가리키는 이슈가 kind:parent이고, 스펙 코멘트가 그 이슈에 있고 쓰기 권한자가 쓴 것이다.
  - 스펙이 형식을 지키고(issue_check.check_stage_spec), `단계`가 부모의 단계 줄 하나와 같다.
  - 바뀐 경로가 모두 `수정 범위` 안이다. `ADR NNN` 줄은 그 번호의 ADR 파일을 뜻한다.
  - 부모에 이 스펙의 지문을 적은 판정 코멘트가 있다. 판정이 승인인지는 보지 않는다.
  - 부모를 닫는 PR이면 ADR에 그 부모를 가리키는 `> 미구현` 줄이 남아 있지 않다.
파일은 작업 트리가 아니라 PR의 base와 head 커밋에서 읽는다. 완료 조건의 명령은 실행하지 않는다.

Usage:
  python3 scripts/harness/spec_check.py --repo O/R --pr N
  python3 scripts/harness/spec_check.py --fingerprint --body-file F
exit 0 통과나 대상 아님, 1 어긋남
exit 2 PR, 이슈, 파일 목록, 규칙 파일, --body-file의 파일을 읽지 못했거나 읽을 ADR 파일이 상한을 넘음
"""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from urllib.parse import quote

import github_api
import issue_check
import pr_risk
from adr_gate import unimplemented_lines
from check_docs import glob_to_regex
from review_bot.text import log_line, plain

PARENT_KIND = "kind:parent"
ISSUE_LINE = re.compile(r"^(?P<verb>Refs|Closes) #(?P<issue>\d+)\b")
# 정한 꼴이 아닌 이슈 줄. 이슈 줄이 없는 PR로 지나치지 않으려고 찾는다.
OTHER_ISSUE_LINE = re.compile(r"^\s*(?:[-*+]\s+)?(?:refs|close[sd]?|fix(?:e[sd])?|resolve[sd]?):?\s+#(?P<issue>\d+)\b", re.I)
SPEC_URL = re.compile(r"https://github\.com/(?P<repo>[^/\s]+/[^/\s]+)/issues/(?P<issue>\d+)#issuecomment-(?P<comment>\d+)")
VERDICT = re.compile(r"^<!-- stage-verdict ([0-9a-f]{12}) -->\s*$")
ADR_PATH = re.compile(r"^docs/decisions/\d{3}-[^/]+\.md$")
PASS, SKIP, FAIL = "통과", "대상 아님", "어긋남"
MESSAGE_MAX = 400
# 파일마다 API를 한 번 부르므로 두는 상한
ADR_FILES_MAX = 300


class Unreadable(Exception):
    """PR, 이슈, 파일을 읽지 못했다. 통과나 어긋남으로 세지 않는다."""


def read(*args: str) -> str:
    try:
        return github_api.gh(*args)
    except (OSError, RuntimeError) as exc:
        raise Unreadable(str(exc)) from exc


def read_json(path: str) -> dict:
    try:
        return json.loads(read(path))
    except ValueError as exc:
        raise Unreadable(f"{path}의 응답을 읽지 못했다: {exc}") from exc


def tree_paths(repo: str, sha: str) -> list[str]:
    tree = read_json(f"repos/{repo}/git/trees/{sha}?recursive=1")
    if tree.get("truncated"):
        raise Unreadable(f"커밋 {sha[:7]}의 파일 목록이 잘려서 왔다")
    return [item["path"] for item in tree["tree"] if item["type"] == "blob"]


def file_text(repo: str, sha: str, path: str) -> str:
    return read(f"repos/{repo}/contents/{quote(path)}?ref={sha}", "-H", "Accept: application/vnd.github.raw+json")


def fingerprint(spec: str) -> str:
    """`확인 필요` 항목을 빼고 줄 끝과 앞뒤 빈 줄을 정리한 스펙의 해시. 코드 블록 안의 제목은 항목으로 보지 않는다."""
    kept = []
    in_code = skipping = False
    for line in spec.replace("\r\n", "\n").split("\n"):
        if issue_check.FENCE.match(line.strip()):
            in_code = not in_code
        elif not in_code and (header := issue_check.HEADER.match(line)):
            skipping = header.group(1) == "확인 필요"
        if not skipping:
            kept.append(line.rstrip())
    return hashlib.sha256("\n".join(kept).strip().encode("utf-8")).hexdigest()[:12]


def issue_lines(body: str) -> list[dict]:
    """본문의 이슈 줄. 줄마다 동사, 이슈 번호, 스펙 코멘트의 URL 목록을 갖는다. 정한 꼴이 아닌 줄의 동사는 빈 글이다."""
    found = []
    for line in body.splitlines():
        exact = ISSUE_LINE.match(line)
        if matched := exact or OTHER_ISSUE_LINE.match(line):
            urls = [url.groupdict() for url in SPEC_URL.finditer(line)]
            found.append({"verb": exact.group("verb") if exact else "", "issue": int(matched.group("issue")), "urls": urls})
    return found


def in_scope(path: str, scope: str) -> bool:
    """경로가 `수정 범위`의 한 줄에 드는지 본다. 줄은 파일, 디렉터리(그 아래 모두), glob(`*`는 디렉터리를 넘지 않는다), `ADR NNN`(그 번호의 파일)이다."""
    for line in scope.splitlines():
        if adr := issue_check.ADR_REF.match(line.strip().lstrip("-").strip()):
            if path.startswith(f"docs/decisions/{adr.group(1)}-"):
                return True
            continue
        token = issue_check.path_token(line) if line.strip() else ""
        if token and (path == token or path.startswith(token.rstrip("/") + "/") or glob_to_regex(token).match(path)):
            return True
    return False


def scope_errors(files: list[dict], scope: str) -> list[str]:
    names = [item["filename"] for item in files]
    names += [item["previous_filename"] for item in files if item.get("status") == "renamed" and item.get("previous_filename")]
    return [f"수정 범위: `{name}`이 스펙의 범위 밖이다" for name in names if not in_scope(name, scope)]


def stage_errors(stage: str, parent_body: str, pr: int) -> list[str]:
    lines = [issue_check.STAGE_LINE.match(line.rstrip()) for line in issue_check.sections(parent_body).get("단계", "").splitlines()]
    same = [line for line in lines if line and f"{line.group('layer')}: {line.group('title')}" == stage]
    if len(same) != 1:
        return [f"단계: 부모의 단계 줄 가운데 `{stage}`와 같은 줄이 {len(same)}개다"]
    number = same[0].group("number")
    if number and number != str(pr):
        return [f"단계: 부모의 단계 줄에 이 PR이 아니라 #{number}이 적혀 있다"]
    return []


def trusted(comment: dict, rules: dict) -> bool:
    return comment.get("author_association") in rules["trustedAuthorAssociations"]


def verdict_errors(spec: str, comments: list[dict], rules: dict) -> list[str]:
    wanted = fingerprint(spec)
    for comment in comments:
        matched = VERDICT.match((comment.get("body") or "").split("\n", 1)[0])
        if matched and matched.group(1) == wanted and trusted(comment, rules):
            return []
    return [f"판정: 이 스펙의 지문 `{wanted}`을 적은 판정 코멘트가 부모에 없다. 판정 뒤에 스펙이 바뀌었으면 다시 판정받는다"]


def unimplemented_errors(repo: str, sha: str, parent: int) -> list[str]:
    mark = re.compile(rf"^\s*> 미구현\. 이슈 #{parent}\.")
    paths = [path for path in tree_paths(repo, sha) if ADR_PATH.match(path)]
    if len(paths) > ADR_FILES_MAX:
        raise Unreadable(f"ADR 파일이 {len(paths)}개로 상한 {ADR_FILES_MAX}개를 넘는다")
    with ThreadPoolExecutor(8) as pool:
        texts = list(pool.map(lambda path: file_text(repo, sha, path), paths))
    errors = []
    for path, text in zip(paths, texts):
        lines = text.splitlines()
        errors += [f"미구현: {path}:{no}에 부모를 가리키는 `> 미구현` 줄이 남아 있다" for no in unimplemented_lines(text) if mark.match(lines[no - 1])]
    return errors


def spec_errors(repo: str, info: dict, spec: str, parent_body: str, comments: list[dict], rules: dict) -> list[str]:
    number, base = info["number"], info["base"]["sha"]
    tracked = tree_paths(repo, base)
    ledger = set()
    if issue_check.LEDGER in tracked:
        rows = file_text(repo, base, issue_check.LEDGER).splitlines()
        ledger = {row.group(1) for line in rows if (row := issue_check.LEDGER_ROW.match(line))}
    errors = [f"형식: {error}" for error in issue_check.check_stage_spec(spec, rules, tracked, ledger)]
    found = issue_check.sections(spec)
    if stage := found.get("단계"):
        errors += stage_errors(stage, parent_body, number)
    if scope := found.get("수정 범위"):
        files = pr_risk.fetch_files(repo, number)
        if files is None:
            raise Unreadable(f"PR #{number}의 파일 목록을 다 읽지 못했다")
        errors += scope_errors(files, scope)
    return errors + verdict_errors(spec, comments, rules)


def parent_bodies(repo: str) -> dict[int, str]:
    """부모 이슈의 번호와 본문. 한 번에 읽어 PR 본문의 이슈 줄 수만큼 API를 부르지 않는다."""
    path = f"repos/{repo}/issues?labels={PARENT_KIND}&state=all&per_page=100"
    try:
        items = github_api.json_lines(read(path, "--paginate", "--jq", ".[] | {number, body} | @json"))
    except ValueError as exc:
        raise Unreadable(f"부모 이슈 목록의 응답을 읽지 못했다: {exc}") from exc
    return {item["number"]: item["body"] or "" for item in items}


def compare(repo: str, pr: int, rules: dict) -> tuple[str, list[str]]:
    """대조 결과와 까닭. 결과가 `대상 아님`이면 까닭 하나, `어긋남`이면 어긋난 것의 목록이다."""
    info = read_json(f"repos/{repo}/pulls/{pr}")
    lines = issue_lines(info.get("body") or "")
    if not lines:
        return SKIP, ["본문에 이슈 줄이 없다"]
    parents = parent_bodies(repo)
    urls = [url for line in lines for url in line["urls"]]
    if not urls and not any(line["issue"] in parents for line in lines):
        return SKIP, ["부모 이슈의 단계가 아니다"]
    if len(lines) != 1 or len(urls) != 1:
        return FAIL, [f"이슈 줄: 이슈 줄 하나에 스펙 코멘트의 URL 하나를 적는다(지금 이슈 줄 {len(lines)}개, URL {len(urls)}개)"]
    line, url = lines[0], urls[0]
    if not line["verb"]:
        return FAIL, ["이슈 줄: 줄 첫머리에 `Refs #N`이나 `Closes #N`으로 적는다"]
    if line["issue"] not in parents:
        return FAIL, [f"이슈 줄: #{line['issue']}에 `{PARENT_KIND}` 레이블이 없다"]
    comments = parent_comments(repo, line["issue"])
    spec = next((comment for comment in comments if comment["id"] == int(url["comment"])), None)
    if spec is None or url["repo"].lower() != repo.lower() or int(url["issue"]) != line["issue"]:
        return FAIL, [f"이슈 줄: URL의 코멘트가 #{line['issue']}의 코멘트가 아니다"]
    if not trusted(spec, rules):
        return FAIL, ["스펙: 쓰기 권한자가 쓴 코멘트가 아니다. 스펙으로 읽지 않는다"]
    errors = spec_errors(repo, info, spec["body"], parents[line["issue"]], comments, rules)
    if line["verb"] == "Closes":
        errors += unimplemented_errors(repo, info["head"]["sha"], line["issue"])
    return (FAIL, errors) if errors else (PASS, [])


def parent_comments(repo: str, issue: int) -> list[dict]:
    try:
        return github_api.issue_comments(repo, issue)
    except (OSError, RuntimeError, ValueError) as exc:
        raise Unreadable(str(exc)) from exc


def render(outcome: str, reasons: list[str]) -> str:
    """경로와 단계 이름은 PR과 이슈가 정하는 값이라 한 줄로 줄이고 Actions 로그의 명령으로 읽히지 않게 적는다."""
    if outcome == SKIP:
        return f"스펙 대조: {SKIP}({reasons[0]})\n"
    return "\n".join([f"스펙 대조: {outcome}", *(f"- {log_line(plain(reason, MESSAGE_MAX))}" for reason in reasons)]) + "\n"


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--repo")
    parser.add_argument("--pr", type=int)
    parser.add_argument("--fingerprint", action="store_true")
    parser.add_argument("--body-file", type=Path)
    args = parser.parse_args(argv)
    if args.fingerprint:
        if not args.body_file or args.repo or args.pr:
            parser.error("--fingerprint는 --body-file만 함께 준다")
        try:
            print(fingerprint(args.body_file.read_text(encoding="utf-8")))
        except (OSError, ValueError) as exc:
            print(f"스펙 파일을 읽지 못했다: {exc}", file=sys.stderr)
            return 2
        return 0
    if not args.repo or not args.pr or args.body_file:
        parser.error("--repo와 --pr, 또는 --fingerprint와 --body-file을 준다")
    try:
        rules = issue_check.load_rules(issue_check.DEFAULT_RULES)
    except (OSError, ValueError) as exc:
        print(f"규칙 파일을 읽지 못했다: {exc}", file=sys.stderr)
        return 2
    try:
        outcome, reasons = compare(args.repo, args.pr, rules)
    except Unreadable as exc:
        print(f"스펙 대조: 읽지 못함\n{exc}", file=sys.stderr)
        return 2
    print(render(outcome, reasons), end="")
    return 1 if outcome == FAIL else 0


if __name__ == "__main__":
    sys.exit(main())
