"""ADR을 보관 저장소로 옮기는 PR의 자동 병합 조건을 확인한다. 옮긴 문장이 맞는지는 보지 않는다."""
from __future__ import annotations

import html
import re
from dataclasses import dataclass
from pathlib import Path
from urllib.parse import quote

import adr_gate
import archive_pr_check
from _utils import git, git_paths
from wording_only import REGULAR_FILE, common_ancestor, read_blob

INDEX = f"{archive_pr_check.DECISIONS}README.md"
ADR_PATH = re.compile(rf"{re.escape(archive_pr_check.DECISIONS)}(\d{{3}})-[^/]+\.md")
ARCHIVE_URL = f"https://github.com/{archive_pr_check.ARCHIVE_REPO}/blob/main/"
TABLE_HEAD = ["ADR", "결정", "지금 적은 자리"]
UNCONFIRMED_SECTION = "\n#### 봇이 확인하지 못한 것\n"
NUMBERS = r"\d{3}(?:(?:, |[과와] )\d{3})*"
ARCHIVE_ITEM = re.compile(
    rf"- 보관 저장소(?: {re.escape(archive_pr_check.ARCHIVE_REPO)})?에 "
    rf"(?:(?:한|두|세|네|다섯|\d+개) )?ADR(?: {NUMBERS})? 파일이 "
    r"(?:(?:실제로 )?있는지|병합(?:됐|되었)는지|(?:병합되어 |있어 )?새 링크가 열리는지)는 확인하지 못했다\."
)


@dataclass(frozen=True)
class Change:
    path: str
    status: str
    old_mode: str
    new_mode: str
    old_blob: str

    @property
    def number(self) -> str | None:
        matched = ADR_PATH.fullmatch(self.path)
        return matched.group(1) if matched and self.status == "D" and self.old_mode == REGULAR_FILE else None

    @property
    def name(self) -> str:
        return Path(self.path).name

    def is_edit_of(self, paths: tuple[str, ...]) -> bool:
        return self.path in paths and self.status == "M" and (self.old_mode, self.new_mode) == (REGULAR_FILE, REGULAR_FILE)


@dataclass(frozen=True)
class Archiving:
    """ADR을 하나 이상 지운 변경."""

    base: str
    head: str
    changes: list[Change]

    @property
    def removed(self) -> list[Change]:
        return [change for change in self.changes if change.number]

    @property
    def numbers(self) -> set[str]:
        return {change.number for change in self.removed}


def read_text(root: Path, blob: str) -> str:
    return read_blob(root, blob).decode("utf-8")


def find(root: Path, base: str, head: str) -> Archiving | None:
    """base와 head 사이에서 ADR을 지운 변경을 찾는다(없으면 None)."""
    ancestor = common_ancestor(root, base, head)
    fields = git_paths("diff", "--raw", "--no-abbrev", "--ignore-submodules=none", ancestor, head, "--", cwd=root)
    changes = []
    for meta, path in zip(fields[::2], fields[1::2], strict=True):
        old_mode, new_mode, old_blob, _, status = meta.removeprefix(":").split(" ")
        changes.append(Change(path, status, old_mode, new_mode, old_blob))
    archiving = Archiving(ancestor, head, changes)
    return archiving if archiving.removed else None


def commit_reasons(root: Path, archiving: Archiving, docs: tuple[str, ...]) -> list[str]:
    """커밋에 든 파일이 이관의 조건을 어긴 사유를 모은다."""
    others = [change for change in archiving.changes if not (change.number or change.is_edit_of((INDEX, *docs)))]
    reasons = [f"이관할 때 바꿀 수 없는 파일 {len(others)}개"] if others else []
    if index_at(root, archiving.head) != expected_index(root, archiving):
        reasons.append("ADR 목록에서 지운 ADR의 링크를 보관 저장소의 주소로 바꾼 것 말고도 바뀐 것이 있음")
    for change in archiving.removed:
        if adr_gate.unimplemented_lines(read_text(root, change.old_blob)):
            reasons.append(f"ADR {change.number}에 `> 미구현` 표시가 있음")
        if adr_gate.path_references(root, change.number, change.path, archiving.head):
            reasons.append(f"ADR {change.number}을 파일 경로로 가리키는 곳이 있음")
    return reasons


def index_at(root: Path, commit: str) -> str:
    found = git("rev-parse", "--verify", "--quiet", f"{commit}:{INDEX}", cwd=root, check=False)
    return read_text(root, found.stdout.strip()) if found.returncode == 0 else ""


def expected_index(root: Path, archiving: Archiving) -> str:
    text = index_at(root, archiving.base)
    for change in archiving.removed:
        text = text.replace(f"]({change.name})", f"]({ARCHIVE_URL}{change.name})")
    return text


def pull_reasons(root: Path, repo: str, info: dict, archiving: Archiving, docs: tuple[str, ...]) -> list[str]:
    """보관 사본, 열린 이슈, 본문의 이관 표가 조건을 어긴 사유를 모은다."""
    reasons = []
    for change in archiving.removed:
        reasons += copy_reasons(change, read_text(root, change.old_blob), info["number"])
        reasons += [f"ADR {change.number}의 열린 이슈 #{issue['number']}이 있음" for issue in adr_gate.open_issues(repo, change.number)]
    return reasons + table_reasons(info["body"] or "", archiving, docs)


def copy_reasons(change: Change, original: str, pr: int) -> list[str]:
    try:
        copy = archive_pr_check.api(f"repos/{archive_pr_check.ARCHIVE_REPO}/contents/{quote(change.name)}?ref=main", raw=True)
    except archive_pr_check.NotFound:
        return [f"보관 저장소에 ADR {change.number}의 파일이 없음"]
    note, source = archive_pr_check.split_note(copy)
    if note is None or source != original:
        return [f"보관 저장소의 ADR {change.number}이 지운 파일과 다름"]
    return [] if int(note.group(3)) == pr else [f"보관 저장소의 ADR {change.number}이 다른 PR에서 옮긴 것임"]


def table_rows(body: str) -> list[list[str]]:
    rows, in_table = [], False
    for line in body.splitlines():
        cells = [cell.strip() for cell in re.split(r"(?<!\\)\|", line.strip())[1:-1]]
        if cells == TABLE_HEAD:
            in_table = True
        elif len(cells) != len(TABLE_HEAD):
            in_table = False
        elif in_table and all(cells) and not re.fullmatch(r":?-+:?", cells[0]):
            rows.append(cells)
    return rows


def table_reasons(body: str, archiving: Archiving, docs: tuple[str, ...]) -> list[str]:
    rows = table_rows(body)
    listed = {number for adr, _, _ in rows for number in re.findall(r"(?<!\d)\d{3}(?!\d)", adr)}
    places = {path for _, _, place in rows for path in re.findall(r"`([^`]+)`", place)}
    edited = [change.path for change in archiving.changes if change.is_edit_of(docs)]
    return [
        *(f"본문의 이관 표에 ADR {number}이 없음" for number in sorted(archiving.numbers - listed)),
        *(f"본문의 이관 표에 바뀐 문서 `{path}`가 없음" for path in edited if path not in places),
    ]


def without_archive_items(summary: str, numbers: set[str]) -> str:
    """검토 봇의 요약에서 보관 사본만 확인하지 못했다는 절을 뺀다."""
    before, found, rest = summary.partition(UNCONFIRMED_SECTION)
    if not found:
        return summary
    items, _, after = rest.partition("\n\n")
    return f"{before}\n\n{after}" if all(is_archive_item(item, numbers) for item in items.split("\n")) else summary


def is_archive_item(item: str, numbers: set[str]) -> bool:
    text = html.unescape(re.sub(r"</?code>", "", item))
    return ARCHIVE_ITEM.fullmatch(text) is not None and set(re.findall(r"\d{3}(?!개)", text)) <= numbers
