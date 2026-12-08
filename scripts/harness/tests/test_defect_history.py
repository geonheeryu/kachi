"""결함 이력 파일이 스크립트가 읽는 네 칸 형식을 지키는지 검사한다."""

from __future__ import annotations

import json
import re
import unittest

import pr_review
from helpers import SCRIPTS_DIR

ROOT = SCRIPTS_DIR.parent.parent
HISTORY = ROOT / ".agents" / "pr-review-defect-history.md"
SOURCE = re.compile(r"^(PR #\d+|ADR \d{3}|docs/)")


def entries() -> list[str]:
    lines, inside = [], False
    for line in HISTORY.read_text(encoding="utf-8").splitlines():
        if line.startswith("## "):
            inside = line.strip() == "## 이력"
            continue
        if inside and line.startswith("- "):
            lines.append(line)
    return lines


class DefectHistoryFormatTest(unittest.TestCase):
    def test_every_entry_has_four_cells(self):
        self.assertTrue(entries())
        for line in entries():
            with self.subTest(line=line[:60]):
                self.assertIsNotNone(pr_review.parse_history_line(line))

    def test_source_cell_points_to_pr_adr_or_doc(self):
        for line in entries():
            with self.subTest(line=line[:60]):
                self.assertRegex(pr_review.parse_history_line(line)[3], SOURCE)

    def test_line_count_within_limit(self):
        limits = json.loads((ROOT / "scripts" / "doc-paths.json").read_text(encoding="utf-8"))["lineLimits"]
        limit = limits[".agents/pr-review-defect-history.md"]
        self.assertLessEqual(len(HISTORY.read_text(encoding="utf-8").splitlines()), limit)


if __name__ == "__main__":
    unittest.main()
