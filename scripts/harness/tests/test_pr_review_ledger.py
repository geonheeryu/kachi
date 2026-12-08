from __future__ import annotations

import json
import unittest
from unittest import mock

import pr_review
import pr_review_ledger as ledger


def f(fid, grade, status, text="결함", path="src/A.kt"):
    return {"id": fid, "grade": grade, "status": status, "text": text, "path": path, "line": 1, "note": ""}


def pr(number, tier, rules, found, body=""):
    state = {"risk": {"tier": tier, "rules": {r: 1 for r in rules}}, "findings": found}
    return {"number": number, "title": "", "body": body, "merge_commit_sha": f"sha{number}", "state": state}


PRS = [
    pr(1, "high", ["publish-dispatch"], [f("R1-1", "P0", "해결됨"), f("R1-2", "P1", "소명됨", "재시도 없음")]),
    pr(2, "medium", [], [f("R1-1", "P1", "남음"), f("R1-2", "P2", "남음")], body="원인 PR: #1"),
    pr(3, "high", ["publish-dispatch", "service-contract"], [f("R1-1", "P1", "소명됨", "재시도 없음")]),
    {"number": 4, "title": "", "body": "", "merge_commit_sha": "", "state": None},
]


class StatsTest(unittest.TestCase):
    def setUp(self):
        self.stats = ledger.compute_stats(PRS, reverts=1, upper=2)

    def test_counts_by_tier_and_rule(self):
        self.assertEqual(self.stats["by_tier"]["high"], {"PR": 2, "P0": 1, "P1": 2})
        self.assertEqual(self.stats["by_tier"]["기록 없음"], {"PR": 1})
        self.assertEqual(self.stats["by_rule"]["publish-dispatch"]["PR"], 2)

    def test_status_ratio_ignores_p2(self):
        self.assertEqual(self.stats["statuses"], {"해결됨": 1, "소명됨": 2, "남음": 1})
        self.assertEqual(self.stats["status_ratio"]["소명됨"], "50%")

    def test_follow_up_bounds(self):
        self.assertEqual((self.stats["follow_up_lower"], self.stats["follow_up_upper"], self.stats["reverts"]), (1, 2, 1))


class RevertTest(unittest.TestCase):
    def test_revert_messages(self):
        self.assertTrue(ledger.is_revert('Revert "feat: x"\n\nThis reverts commit abc.'))
        self.assertTrue(ledger.is_revert("fix: y\n\nThis reverts commit abc."))
        self.assertFalse(ledger.is_revert("fix: revert 경로 정리"))


class FollowUpTest(unittest.TestCase):
    def test_pairs_from_blame(self):
        pairs = ledger.follow_up_pairs({2: {"sha1", "zzz"}, 3: {"sha3"}}, {"sha1": 1, "sha3": 3})
        self.assertEqual(pairs, {(1, 2)})


class CandidateTest(unittest.TestCase):
    def test_resolved_findings_become_four_cell_lines(self):
        tricky = [pr(5, "high", [], [f("R1-1", "P1", "해결됨", "a · b\n c")])]
        lines = ledger.candidate_lines(PRS + tricky)
        self.assertEqual(len(lines), 2)
        for line in lines:
            self.assertIsNotNone(pr_review.parse_history_line(line), line)
        self.assertIn("PR #5 R1-1", lines[-1])

    def test_repeated_explanations(self):
        self.assertEqual(ledger.repeated_explanations(PRS), ["- 재시도 없음 (PR #1, #3)"])


class FetchMergedTest(unittest.TestCase):
    def test_reads_only_prs_merged_into_default_branch(self):
        calls = []

        def fake(*args):
            calls.append(args)
            if args[0] == "repos/o/r":
                return "trunk\n"
            if args[0].startswith("repos/o/r/pulls?"):
                return json.dumps({"number": 7, "merged_at": "2026-12-01T00:00:00Z", "title": "t"}) + "\n"
            return ""

        with mock.patch.object(ledger, "gh_read", fake):
            merged = ledger.fetch_merged("o/r", 10)
        self.assertEqual([m["number"] for m in merged], [7])
        pulls = [a[0] for a in calls if a[0].startswith("repos/o/r/pulls?")]
        self.assertEqual(len(pulls), 1)
        self.assertIn("base=trunk", pulls[0])
        self.assertIn("state=closed", pulls[0])


if __name__ == "__main__":
    unittest.main()
