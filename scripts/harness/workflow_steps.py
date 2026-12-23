"""GitHub Actions 워크플로를 YAML 라이브러리 없이 줄로 읽는다. 인자 lines는 파일을 줄바꿈으로 나눈 목록이거나 그 일부다."""

from __future__ import annotations


class WorkflowError(Exception):
    """워크플로에서 찾는 값이 없거나 읽을 수 없는 꼴이다. 글에 그 값의 이름이 있다."""


def indent(line: str) -> int:
    return len(line) - len(line.lstrip(" "))


def children(lines: list[str], start: int) -> list[str]:
    """start 줄보다 깊게 들여 쓴 바로 뒤의 줄들. 빈 줄은 블록 안에 든다."""
    base = indent(lines[start])
    end = start + 1
    while end < len(lines) and (not lines[end].strip() or indent(lines[end]) > base):
        end += 1
    while end > start + 1 and not lines[end - 1].strip():
        end -= 1
    return lines[start + 1:end]


def key_line(lines: list[str], key: str, depth: int | None = None) -> int:
    """`key:`로 시작하는 첫 줄의 번호. depth를 주면 그 들여쓰기의 줄만 본다. 목록 항목의 `- key:`도 찾는다."""
    for number, line in enumerate(lines):
        stripped = line.strip().removeprefix("- ")
        if (stripped == f"{key}:" or stripped.startswith(f"{key}: ")) and (depth is None or indent(line) == depth):
            return number
    raise WorkflowError(f"{key}: 줄이 없다")


def value(lines: list[str], key: str) -> str:
    line = lines[key_line(lines, key)]
    return line.split(":", 1)[1].strip()


def body_of(lines: list[str], key: str, depth: int | None = None) -> tuple[list[str], int]:
    """`key:` 아래의 줄과 그 가운데 가장 얕은 들여쓰기."""
    body = children(lines, key_line(lines, key, depth))
    if not body:
        raise WorkflowError(f"{key}: 아래에 줄이 없다")
    return body, min(indent(line) for line in body if line.strip())


def mapping(lines: list[str], key: str, depth: int | None = None) -> dict[str, str]:
    """`key:` 아래 한 단계의 `이름: 값` 줄. 주석 줄은 뺀다."""
    body, inner = body_of(lines, key, depth)
    pairs = {}
    for line in body:
        if indent(line) == inner and not line.strip().startswith("#"):
            name, _, rest = line.strip().partition(":")
            pairs[name] = rest.strip().strip('"')
    return pairs


def block(lines: list[str], key: str) -> str:
    """`key: |` 블록의 글. 블록의 들여쓰기를 걷어 낸다."""
    if value(lines, key) != "|":
        raise WorkflowError(f"{key}: 가 블록(|)이 아니다")
    body, depth = body_of(lines, key)
    return "\n".join(line[depth:] for line in body) + "\n"


def job(lines: list[str], name: str) -> list[str]:
    start = key_line(lines, name, depth=2)
    return [lines[start], *children(lines, start)]


def step(lines: list[str], step_id: str) -> list[str]:
    """id가 step_id인 step의 줄. `- `로 시작하는 step의 첫 줄부터 다음 step 앞까지다."""
    for number, line in enumerate(lines):
        if line.strip().removeprefix("- ") == f"id: {step_id}":
            found = number
            break
    else:
        raise WorkflowError(f"id: {step_id} step이 없다")
    start = found
    while not lines[start].lstrip().startswith("- "):
        start -= 1
    return [lines[start], *children(lines, start)]


def run_lines(lines: list[str]) -> list[tuple[int, str]]:
    """모든 step의 run 글과 줄 번호. 한 줄짜리와 블록 모두다."""
    found = []
    for number, line in enumerate(lines):
        stripped = line.strip().removeprefix("- ")
        if not stripped.startswith("run:"):
            continue
        found.append((number + 1, stripped))
        if stripped == "run: |":
            found += [(number + 2 + offset, body) for offset, body in enumerate(children(lines, number))]
    return found
