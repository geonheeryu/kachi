from __future__ import annotations

import unittest

from helpers import Repo

import adr_gate

ADR = "docs/decisions/011-옛-결정.md"
LEDGER_ROW = "| [011. 옛 결정](./docs/decisions/011-옛-결정.md) | 결정 |\n"
ARCHIVED_ROW = "| [011. 옛 결정](https://github.com/o/archive/blob/main/decisions/011-옛-결정.md) | 결정 |\n"


class GateTests(unittest.TestCase):
    def setUp(self):
        self.repo = Repo()

    def tearDown(self):
        self.repo.cleanup()

    def check(self, issues: list[dict] | None = None) -> list[str]:
        violations, own = adr_gate.check(self.repo.root, "011", lambda number: issues or [])
        self.assertEqual(own, ADR)
        return violations

    def test_all_conditions_pass_when_ledger_points_to_archive(self):
        self.repo.write(ADR, "# 011\n\n## 결정\n\n결정이다.\n")
        self.repo.write("README.md", ARCHIVED_ROW)
        self.repo.commit("adr")
        self.assertEqual(self.check(), [])

    def test_condition_1_unimplemented_mark_fails(self):
        self.repo.write(ADR, "# 011\n\n## 결정\n\n> 미구현. 이슈 #9. 지금 동작은 docs/guide.md\n")
        self.repo.write("README.md", ARCHIVED_ROW)
        self.repo.commit("adr")
        self.assertEqual(self.check(), [f"조건 1: {ADR}:5 `> 미구현` 표시가 남아 있다"])

    def test_condition_2_open_issue_fails(self):
        self.repo.write(ADR, "# 011\n")
        self.repo.write("README.md", ARCHIVED_ROW)
        self.repo.commit("adr")
        self.assertEqual(self.check([{"number": 57, "title": "남은 구현"}]), ["조건 2: 열린 이슈 #57 남은 구현"])

    def test_condition_4_path_reference_fails_and_skips_own_file(self):
        self.repo.write(ADR, "# 011\n\n자기 경로 docs/decisions/011-옛-결정.md\n")
        self.repo.write("README.md", LEDGER_ROW)
        self.repo.write("docs/guide.md", "상세: [ADR 011](decisions/011-옛-결정.md)\n")
        self.repo.commit("adr")
        self.assertEqual(self.check(), ["조건 4: README.md:1", "조건 4: docs/guide.md:1"])

    def test_condition_1_counts_indented_marks_but_not_code_blocks(self):
        self.repo.write(ADR, "# 011\n\n- 결정\n  > 미구현. 이슈 #9. 지금 동작은 docs/guide.md\n\n```\n> 미구현. 이슈 #1. 지금 동작은 x\n```\n")
        self.repo.write("README.md", ARCHIVED_ROW)
        self.repo.commit("adr")
        self.assertEqual(self.check(), [f"조건 1: {ADR}:4 `> 미구현` 표시가 남아 있다"])

    def test_condition_4_counts_relative_links_between_adrs(self):
        self.repo.write(ADR, "# 011\n")
        self.repo.write("README.md", ARCHIVED_ROW)
        self.repo.write("docs/decisions/012-새-결정.md", "# 012\n\n[011](./011-옛-결정.md), [011](011-옛-결정.md)\n")
        self.repo.commit("adr")
        self.assertEqual(self.check(), ["조건 4: docs/decisions/012-새-결정.md:3"])

    def test_harness_test_fixtures_are_not_counted(self):
        self.repo.write(ADR, "# 011\n")
        self.repo.write("README.md", ARCHIVED_ROW)
        self.repo.write("scripts/harness/tests/test_x.py", 'ADR = "docs/decisions/011-옛-결정.md"\n')
        self.repo.commit("adr")
        self.assertEqual(self.check(), [])

    def test_untracked_reference_is_not_counted(self):
        self.repo.write(ADR, "# 011\n")
        self.repo.write("README.md", ARCHIVED_ROW)
        self.repo.commit("adr")
        self.repo.write("notes.md", "decisions/011-옛-결정.md\n")
        self.assertEqual(self.check(), [])

    def test_missing_adr_returns_none(self):
        self.assertEqual(adr_gate.check(self.repo.root, "099", lambda number: []), ([], None))


if __name__ == "__main__":
    unittest.main()
