#!/usr/bin/env python3
"""이슈와 단계 스펙이 prompts/issue-create.md의 형식을 지키고 열린 이슈에 열린 마일스톤이 있는지 검사한다. 형식만 보고 내용의 사실 여부는 보지 않는다.

규칙 값은 .agents/issue-rules.json에 있다. 본문은 `### 항목 이름` 제목으로 항목을 나눈다.
--repo/--issue는 API로 이슈를 읽고, --apply면 format:ok 또는 format:invalid 레이블 하나와 검사 코멘트 하나를 쓴다.
--title/--body-file/--kind는 이슈를 만들기 전에 같은 검사를 로컬에서 돌린다. 이때는 작성자와 마일스톤을 보지 않는다.
--stage-spec/--body-file은 단계 스펙을 부모 이슈의 코멘트로 달기 전에 로컬에서 검사한다.

Usage:
  python3 scripts/harness/issue_check.py --repo O/R --issue N [--apply]
  python3 scripts/harness/issue_check.py --title T --body-file F --kind kind:change
  python3 scripts/harness/issue_check.py --stage-spec --body-file F
exit 0 형식 통과(--apply면 결과와 무관하게 쓰기 완료), 1 형식 위반이나 쓰기 실패, 2 규칙 파일을 읽지 못함
"""
from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path
from urllib.parse import quote

import github_api
from _utils import git_paths

MARKER = "<!-- issue-check -->"
STAGE_SPEC_MARKER = "<!-- stage-spec -->"
FORMAT_LABELS = ("format:ok", "format:invalid")
ROOT = Path(__file__).resolve().parents[2]
DEFAULT_RULES = ROOT / ".agents" / "issue-rules.json"
HEADER = re.compile(r"^###\s+(.+?)\s*$")
FENCE = re.compile(r"^```")
ANGLE_PLACEHOLDER = re.compile(r"^<[^<>]+>$")
COMMENT_ERRORS_MAX = 50
ADR_REF = re.compile(r"^ADR (\d{3})\b")
STAGE_LINE = re.compile(r"^- (?P<layer>[^:\s][^:]*): (?P<title>\S.*?)(?:\s+#(?P<number><[^<>]+>\S*|\S+))?$")
CHECKBOX = re.compile(r"^\s*[-*]\s+\[[ xX]\]")
SIGNAL_TITLE = re.compile(r"^\[signal:([a-z0-9-]+)\] \S")


def load_rules(path: Path) -> dict:
    rules = json.loads(Path(path).read_text(encoding="utf-8"))
    for key in ("titleMax", "needsConfirmationMax", "placeholders", "acceptancePrefixes", "literalOnlyPrefixes", "pathSections", "kinds", "stageSpec", "signalClasses", "trustedAuthorAssociations", "trustedBots"):
        if key not in rules:
            raise ValueError(f"규칙 파일에 `{key}` 키가 없다")
    return rules


def sections(body: str) -> dict[str, str]:
    """`### 이름` 제목으로 나눈 항목. 코드 블록 안의 제목은 항목으로 보지 않는다. 같은 이름이 두 번 나오면 뒤의 것을 버리지 않고 이어 붙인다."""
    found: dict[str, list[str]] = {}
    current = None
    in_code = False
    for line in body.splitlines():
        if FENCE.match(line.strip()):
            in_code = not in_code
        matched = None if in_code else HEADER.match(line)
        if matched:
            current = matched.group(1)
            found.setdefault(current, [])
            continue
        if current is not None:
            found[current].append(line)
    return {name: "\n".join(lines).strip() for name, lines in found.items()}


LEDGER = "docs/decisions/README.md"
LEDGER_ROW = re.compile(r"^\|\s*\[(\d{3})\.")


def ledger_numbers(root: Path) -> set[str]:
    """ADR 목록(docs/decisions/README.md)에 행이 있는 번호. 목록 파일이 없으면 빈 집합이라 모든 `ADR NNN`이 위반이다."""
    ledger = root / LEDGER
    if not ledger.exists():
        return set()
    return {m.group(1) for line in ledger.read_text(encoding="utf-8").splitlines() if (m := LEDGER_ROW.match(line))}


def code_blocks(text: str) -> list[list[str]]:
    blocks: list[list[str]] = []
    current: list[str] | None = None
    for line in text.splitlines():
        if FENCE.match(line.strip()):
            if current is None:
                current = []
            else:
                blocks.append(current)
                current = None
            continue
        if current is not None:
            current.append(line)
    return blocks


def is_placeholder(text: str, rules: dict) -> bool:
    """항목이 비었거나, 자리표시자 낱말 하나만 들었거나, `<...>` 꼴의 줄만 들었는지 본다. `-`만 든 줄은 빈 줄로 센다."""
    lines = [line.strip().lstrip("-").strip() for line in text.splitlines()]
    lines = [line for line in lines if line]
    if not lines:
        return True
    if len(lines) == 1 and lines[0] in rules["placeholders"]:
        return True
    return all(ANGLE_PLACEHOLDER.match(line) for line in lines)


def path_token(line: str) -> str:
    """항목의 줄에서 경로 하나를 꺼낸다. 백틱 안의 값을 먼저 쓰고, `파일:줄`과 `#절`은 뗀다."""
    text = line.strip().lstrip("-").strip()
    ticked = re.search(r"`([^`]+)`", text)
    token = ticked.group(1) if ticked else (text.split() or [""])[0]
    return re.split(r"[:#]", token, maxsplit=1)[0]


def path_errors(name: str, text: str, tracked: list[str], ledger: set[str]) -> list[str]:
    """경로마다 추적 파일이 있는지 본다. `ADR NNN`은 ADR 목록(ledger, docs/decisions/README.md)에 행이 있는지 본다. 보관한 ADR도 목록에 남는다."""
    from check_docs import glob_to_regex

    errors = []
    tracked_set = set(tracked)
    for line in text.splitlines():
        if not line.strip() or line.strip().endswith("(신규)"):
            continue
        stripped = line.strip().lstrip("-").strip()
        adr = ADR_REF.match(stripped)
        if adr:
            if adr.group(1) not in ledger:
                errors.append(f"{name}: ADR {adr.group(1)}의 행이 {LEDGER}의 ADR 목록에 없다")
            continue
        token = path_token(line)
        if not token:
            errors.append(f"{name}: `{stripped}`에서 경로를 찾지 못했다. 한 줄에 경로나 `ADR NNN` 하나를 쓴다")
            continue
        if token in tracked_set or any(rel.startswith(token.rstrip("/") + "/") for rel in tracked):
            continue
        pattern = glob_to_regex(token)
        if any(ch in token for ch in "*?") and any(pattern.match(rel) for rel in tracked):
            continue
        errors.append(f"{name}: `{token}`에 맞는 추적 파일이 없다. 새로 만드는 경로면 줄 끝에 `(신규)`를 적는다")
    return errors


def acceptance_errors(name: str, text: str, rules: dict) -> list[str]:
    blocks = code_blocks(text)
    if len(blocks) != 1:
        return [f"{name}: 명령 코드 블록이 정확히 하나여야 한다(지금 {len(blocks)}개)"]
    commands = [line.strip() for line in blocks[0] if line.strip() and not line.strip().startswith("#")]
    if not commands:
        return [f"{name}: 코드 블록에 명령이 없다"]
    errors = [f"{name}: 허용 접두어로 시작하지 않는 명령 `{cmd}`" for cmd in commands if not cmd.startswith(tuple(rules["acceptancePrefixes"]))]
    if all(cmd.startswith(tuple(rules["literalOnlyPrefixes"])) for cmd in commands):
        errors.append(f"{name}: 리터럴 확인(grep, rg, test)만 있다. 동작을 확인하는 명령을 하나 이상 넣는다")
    return errors


def stage_errors(name: str, text: str, minimum: int) -> list[str]:
    """부모의 단계 목록. 줄마다 `- <계층>: <단계 제목>`이고 PR을 연 단계는 줄 끝에 ` #N`이 붙는다. 진행 상태(체크박스)는 적지 않는다.
    계층이나 단계 제목이 통째로 `<...>`이거나 번호가 `<...>`로 시작하면 자리표시자로 본다. 제목 안의 `Result<T>` 같은 꺾쇠는 보지 않는다."""
    lines = [line.rstrip() for line in text.splitlines() if line.strip()]
    errors = []
    for line in lines:
        if CHECKBOX.match(line):
            errors.append(f"{name}: `{line.strip()}`에 체크박스가 있다. 진행 상태는 적지 않고, 줄 끝에 번호만 적는다")
        elif not (matched := STAGE_LINE.match(line)):
            errors.append(f"{name}: `{line.strip()}` 줄이 `- <계층>: <단계 제목>` 꼴이 아니다. PR을 연 단계는 줄 끝에 ` #N`을 붙인다")
        elif left := [part for part, key in (("계층", "layer"), ("단계 제목", "title")) if ANGLE_PLACEHOLDER.match(matched.group(key))] + (["번호"] if (matched.group("number") or "").startswith("<") else []):
            errors.append(f"{name}: `{line.strip()}`의 {', '.join(left)} 자리에 `<...>` 자리표시자가 남아 있다")
    if len(lines) < minimum:
        errors.append(f"{name}: {len(lines)}줄로 하한 {minimum}줄보다 적다. 단계가 하나면 kind:change나 kind:defect로 쓴다")
    return errors


def section_errors(found: dict[str, str], fields: dict, owner: str, rules: dict) -> list[str]:
    """필수 항목이 있고 비지 않았는지, 정한 항목 말고 다른 항목이 없는지 본다. fields는 `required`와 `optional`이 있는 규칙, owner는 메시지에 쓸 글의 이름이다."""
    errors = []
    allowed = set(fields["required"]) | set(fields["optional"])
    for name in found:
        if name not in allowed:
            errors.append(f"{name}: {owner}의 항목이 아니다")
    for name in fields["required"]:
        if name not in found or is_placeholder(found[name], rules):
            errors.append(f"{name}: 필수 항목이 없거나 비었다")
    for name in fields["optional"]:
        if name in found and is_placeholder(found[name], rules):
            errors.append(f"{name}: 선택 항목이 비었다. 쓸 내용이 없으면 항목을 뺀다")
    return errors


def confirmation_errors(found: dict[str, str], rules: dict) -> list[str]:
    errors = []
    written = [line.strip() for line in found.get("확인 필요", "").splitlines() if line.strip()]
    entries = [line for line in written if line.startswith("- ")]
    if len(entries) != len(written):
        errors.append("확인 필요: 줄마다 `- `로 시작한다")
    if len(entries) > rules["needsConfirmationMax"]:
        errors.append(f"확인 필요: {len(entries)}개로 상한 {rules['needsConfirmationMax']}개를 넘는다")
    if written:
        errors.append("확인 필요: 사용자의 답을 받기 전에는 착수할 수 없다. 답을 반영한 뒤 항목을 지운다")
    return errors


def stage_name_errors(name: str, text: str) -> list[str]:
    """스펙의 `단계`. 부모의 단계 줄에서 앞의 `- `와 끝의 PR 번호를 뗀 한 줄이다."""
    lines = [line.strip() for line in text.splitlines() if line.strip()]
    if len(lines) != 1:
        return [f"{name}: 한 줄이어야 한다(지금 {len(lines)}줄)"]
    if lines[0].startswith("- "):
        return [f"{name}: 앞의 `- `를 뗀다"]
    matched = STAGE_LINE.match(f"- {lines[0]}")
    if not matched or any(ANGLE_PLACEHOLDER.match(matched.group(key)) for key in ("layer", "title")):
        return [f"{name}: `{lines[0]}` 줄이 `<계층>: <단계 제목>` 꼴이 아니다"]
    if matched.group("number"):
        return [f"{name}: 줄 끝의 ` #{matched.group('number')}`을 뗀다. 단계와 PR의 대응은 부모 이슈에만 둔다"]
    return []


def check_stage_spec(body: str, rules: dict, tracked: list[str], ledger: set[str]) -> list[str]:
    """단계 스펙 하나의 형식 위반 목록. 빠지거나 모르는 항목이 있으면 항목 안의 내용은 보지 않는다."""
    fields = rules["stageSpec"]
    # 줄 끝이 \r\n인 본문도 \n인 본문과 같은 길이로 센다.
    text = body.replace("\r\n", "\n").rstrip()
    errors = []
    if text.split("\n", 1)[0].rstrip() != STAGE_SPEC_MARKER:
        errors.append(f"표지: 첫 줄이 `{STAGE_SPEC_MARKER}`가 아니다")
    if len(text) > fields["bodyMax"]:
        errors.append(f"길이: {len(text)}자로 상한 {fields['bodyMax']}자를 넘는다. 단계를 나누거나, 문서에 있는 내용을 경로로 바꾼다")
    found = sections(text)
    if missing := section_errors(found, fields, "단계 스펙", rules):
        return errors + missing
    errors.extend(stage_name_errors("단계", found["단계"]))
    errors.extend(path_errors("수정 범위", found["수정 범위"], tracked, ledger))
    errors.extend(acceptance_errors("완료 조건", found["완료 조건"], rules))
    errors.extend(confirmation_errors(found, rules))
    return errors


def signal_errors(title: str, found: dict[str, str], kind: dict, rules: dict) -> list[str]:
    errors = []
    matched = SIGNAL_TITLE.match(title)
    if not matched:
        return ["제목: `[signal:<class>] <job>: <실패 대상>` 꼴이 아니다"]
    signal_class = matched.group(1)
    if signal_class not in rules["signalClasses"]:
        errors.append(f"제목: 신호 class `{signal_class}` 값이 규칙 파일에 없다")
    blocks = code_blocks(found.get("신호", ""))
    if len(blocks) != 1:
        return errors + ["신호: JSON 코드 블록이 정확히 하나여야 한다"]
    try:
        data = json.loads("\n".join(blocks[0]))
    except json.JSONDecodeError:
        return errors + ["신호: JSON으로 읽을 수 없다"]
    if not isinstance(data, dict) or sorted(data) != sorted(kind["signalKeys"]):
        errors.append(f"신호: 키가 {', '.join(kind['signalKeys'])}여야 한다")
    elif data.get("class") != signal_class:
        errors.append("신호: class가 제목의 class와 다르다")
    return errors


def check(title: str, body: str, labels: list[str], rules: dict, tracked: list[str], ledger: set[str], author: dict | None = None) -> tuple[str | None, list[str]]:
    """이슈 하나의 형식 위반 목록과 종류. author가 None이면 작성자를 보지 않는다."""
    errors = []
    if author is not None:
        trusted = author.get("association") in rules.get("trustedAuthorAssociations", []) or author.get("login") in rules.get("trustedBots", [])
        if not trusted:
            return None, ["작성자: 쓰기 권한자나 워크플로 봇이 쓴 이슈가 아니다. 이 이슈는 일감으로 읽지 않는다"]
    kinds = [label for label in labels if label in rules["kinds"]]
    if len(kinds) != 1:
        return None, [f"종류: {', '.join(rules['kinds'])} 가운데 레이블 하나를 붙인다(지금 {len(kinds)}개)"]
    kind_name = kinds[0]
    kind = rules["kinds"][kind_name]
    if len(title) > rules["titleMax"]:
        errors.append(f"제목: {len(title)}자로 상한 {rules['titleMax']}자를 넘는다")
    found = sections(body)
    errors.extend(section_errors(found, kind, kind_name, rules))
    if errors:
        return kind_name, errors
    for name in rules["pathSections"]:
        if name in found:
            errors.extend(path_errors(name, found[name], tracked, ledger))
    if kind.get("acceptance"):
        errors.extend(acceptance_errors(kind["acceptance"], found[kind["acceptance"]], rules))
    if kind.get("stages"):
        errors.extend(stage_errors(kind["stages"], found[kind["stages"]], kind["stagesMin"]))
    reproduced = any(any(line.strip() for line in block) for block in code_blocks(found.get("재현", "")))
    no_means = re.match(r"^재현 수단 없음:\s*\S", found.get("재현", ""))
    if kind_name == "kind:defect" and not reproduced and not no_means:
        errors.append("재현: 실패하는 명령의 코드 블록이나 `재현 수단 없음: <까닭>` 한 줄이 있어야 한다")
    if kind_name == "kind:signal":
        errors.extend(signal_errors(title, found, kind, rules))
    errors.extend(confirmation_errors(found, rules))
    return kind_name, errors


def milestone_errors(issue: dict, kind: str | None, rules: dict) -> list[str]:
    """열린 이슈에 열린 마일스톤이 있는지 본다. 규칙에 `milestone`이 없는 종류와 닫힌 이슈는 보지 않는다."""
    has_open = (issue.get("milestone") or {}).get("state") == "open"
    if issue.get("state") != "open" or has_open or not rules["kinds"].get(kind, {}).get("milestone"):
        return []
    return ["마일스톤: 열린 이슈에 열린 마일스톤이 없다. 할 순서에 맞는 마일스톤을 붙인다"]


def render(kind: str | None, errors: list[str]) -> str:
    head = f"{MARKER}\n**형식 검사: {'통과' if not errors else '위반'}**"
    if kind:
        head += f" · 종류 `{kind}`"
    lines = [head, ""]
    lines.extend(f"- {error}" for error in errors[:COMMENT_ERRORS_MAX])
    if len(errors) > COMMENT_ERRORS_MAX:
        lines.append(f"- 그 밖에 {len(errors) - COMMENT_ERRORS_MAX}건")
    lines.append("")
    lines.append("형식은 `prompts/issue-create.md`, 규칙 값은 `.agents/issue-rules.json`에 있다. 이 코멘트는 이슈 이벤트마다 `main`의 검사기로 다시 계산한다.")
    return "\n".join(lines) + "\n"


def render_stage_spec(errors: list[str]) -> str:
    lines = [f"단계 스펙의 형식 검사: {'통과' if not errors else '위반'}"]
    lines.extend(f"- {error}" for error in errors)
    lines.append("형식은 `prompts/issue-create.md` 5절, 규칙 값은 `.agents/issue-rules.json`의 `stageSpec`에 있다.")
    return "\n".join(lines) + "\n"


def label_changes(current: set[str], ok: bool) -> tuple[list[str], list[str]]:
    target = FORMAT_LABELS[0] if ok else FORMAT_LABELS[1]
    add = [] if target in current else [target]
    return add, sorted((current & set(FORMAT_LABELS)) - {target})


def find_own_comment(comments: list[dict]) -> dict | None:
    """워크플로 계정이 쓴 검사 코멘트. 다른 계정이 marker를 흉내 낸 코멘트는 무시한다."""
    for comment in reversed(comments):
        login = (comment.get("user") or {}).get("login")
        if login == github_api.BOT_LOGIN and (comment.get("body") or "").startswith(MARKER):
            return comment
    return None


def fetch_issue(repo: str, number: int) -> dict:
    return json.loads(github_api.gh(f"repos/{repo}/issues/{number}"))


def remove_label(repo: str, number: int, name: str) -> None:
    github_api.gh(f"repos/{repo}/issues/{number}/labels/{quote(name, safe='')}", "-X", "DELETE")


def apply(repo: str, number: int, current: set[str], kind: str | None, errors: list[str]) -> None:
    """옛 레이블을 지우고, 코멘트를 쓰고, 새 레이블을 단다. 중간에 실패하면 `format:ok`가 없는 쪽으로 남는다."""
    gh = github_api.gh
    add, remove = label_changes(current, not errors)
    for name in remove:
        remove_label(repo, number, name)
    own = find_own_comment(github_api.issue_comments(repo, number))
    payload = json.dumps({"body": render(kind, errors)})
    if own:
        gh(f"repos/{repo}/issues/comments/{own['id']}", "-X", "PATCH", "--input", "-", stdin=payload)
    else:
        gh(f"repos/{repo}/issues/{number}/comments", "-X", "POST", "--input", "-", stdin=payload)
    if add:
        gh(f"repos/{repo}/issues/{number}/labels", "-X", "POST", "--input", "-", stdin=json.dumps({"labels": add}))


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--repo")
    parser.add_argument("--issue", type=int)
    parser.add_argument("--apply", action="store_true")
    parser.add_argument("--title")
    parser.add_argument("--body-file", type=Path)
    parser.add_argument("--kind")
    parser.add_argument("--stage-spec", action="store_true")
    parser.add_argument("--rules", type=Path, default=DEFAULT_RULES)
    args = parser.parse_args(argv)
    try:
        rules = load_rules(args.rules)
    except (OSError, ValueError, json.JSONDecodeError) as exc:
        print(f"규칙 파일을 읽지 못했다: {exc}", file=sys.stderr)
        return 2
    tracked = git_paths("ls-files", cwd=ROOT)
    ledger = ledger_numbers(ROOT)
    if args.stage_spec:
        if not args.body_file or args.repo or args.issue or args.apply or args.title is not None or args.kind:
            parser.error("--stage-spec은 --body-file만 함께 준다")
        errors = check_stage_spec(args.body_file.read_text(encoding="utf-8"), rules, tracked, ledger)
        print(render_stage_spec(errors), end="")
        return 0 if not errors else 1
    if args.repo and args.issue:
        try:
            issue = fetch_issue(args.repo, args.issue)
        except (RuntimeError, ValueError, OSError) as exc:
            print(f"이슈를 읽지 못했다: {exc}", file=sys.stderr)
            if args.apply:
                try:
                    remove_label(args.repo, args.issue, FORMAT_LABELS[0])
                except (RuntimeError, ValueError, OSError):
                    pass
            return 1
        labels = [label["name"] for label in issue.get("labels", [])]
        author = {"association": issue.get("author_association"), "login": (issue.get("user") or {}).get("login")}
        kind, errors = check(issue.get("title") or "", issue.get("body") or "", labels, rules, tracked, ledger, author)
        errors.extend(milestone_errors(issue, kind, rules))
        if args.apply:
            try:
                apply(args.repo, args.issue, set(labels), kind, errors)
            except (RuntimeError, ValueError, OSError) as exc:
                print(f"검사 결과를 쓰지 못했다: {exc}", file=sys.stderr)
                return 1
            print(render(kind, errors), end="")
            return 0
    elif args.title is not None and args.body_file and args.kind:
        kind, errors = check(args.title, args.body_file.read_text(encoding="utf-8"), [args.kind], rules, tracked, ledger)
    else:
        parser.error("--repo와 --issue, --title·--body-file·--kind, --stage-spec·--body-file 가운데 하나를 준다")
        return 2
    print(render(kind, errors), end="")
    return 0 if not errors else 1


if __name__ == "__main__":
    sys.exit(main())
