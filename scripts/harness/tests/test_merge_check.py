from __future__ import annotations

import contextlib
import io
import json
import os
import unittest
from datetime import datetime, timedelta, timezone
from pathlib import Path
from unittest import mock

import helpers

import github_api
import merge_check
import merge_pulls
import merge_report
from review_fakes import AUTHOR, comment
from workflow_steps import job, mapping, run_lines, value

REPO = f"{AUTHOR}/kachi"
NOW = datetime(2026, 12, 10, 12, tzinfo=timezone.utc)
COMMIT = "c" * 40
WORKFLOW = (helpers.SCRIPTS_DIR.parents[1] / ".github" / "workflows" / "merge-check.yml").read_text(encoding="utf-8").splitlines()


def ago(**span) -> str:
    return merge_check.timestamp(NOW - timedelta(**span))


def verdict(body, updated_at=None, login=github_api.BOT_LOGIN):
    return {**comment(50, login, body), "updated_at": updated_at or ago(minutes=30)}


def target(updated_at):
    return verdict(merge_report.render("active", "a" * 40, []), updated_at)


class FakeGitHub:
    """github_api.gh 자리에 끼워 병합된 PR, 열린 PR, 코멘트, 실행 기록을 돌려주는 대역."""

    def __init__(self):
        self.merged, self.open, self.comments = [], [], {}
        self.succeeded_at = ago(minutes=30)
        self.unreadable = set()
        self.searches, self.writes = [], []

    def __call__(self, path, *args, stdin=None, check=True, token=None):
        if path in self.unreadable:
            raise RuntimeError(f"gh api {path} 실패: 502")
        if stdin is not None:
            self.writes.append((path, json.loads(stdin)["body"]))
            return ""
        if path == "graphql":
            self.searches += [arg for arg in args if arg.startswith("search=")]
            return "\n".join(map(str, self.merged))
        if path.startswith(f"repos/{REPO}/pulls?state=open"):
            return "\n".join(map(str, self.open))
        if path.startswith(f"repos/{REPO}/actions/workflows/merge-policy.yml/runs?status=success"):
            return json.dumps({"workflow_runs": [{"created_at": self.succeeded_at}] if self.succeeded_at else []})
        number = int(path.removesuffix("/comments").rsplit("/", 1)[1])
        if path == f"repos/{REPO}/issues/{number}/comments":
            return "\n".join(json.dumps(item) for item in self.comments.get(number, []))
        if path == f"repos/{REPO}/pulls/{number}":
            return json.dumps({"number": number, "title": "docs: 주석 정리", "merge_commit_sha": COMMIT})
        raise AssertionError(f"모르는 호출 {path}")


class CheckTests(unittest.TestCase):
    def setUp(self):
        self.gh = FakeGitHub()
        self.sent = []
        self.slack_works = True
        self.changed_files = 0

    def notify(self, url, text):
        self.sent.append(text)
        return self.slack_works

    def run_check(self, policy=merge_check.POLICY) -> tuple[bool, str]:
        out = io.StringIO()
        with (
            mock.patch.object(github_api, "gh", self.gh),
            mock.patch.object(merge_pulls, "notify", self.notify),
            mock.patch.object(merge_pulls, "changed_code", side_effect=lambda *_: self.changed_files),
            contextlib.redirect_stdout(out),
        ):
            return merge_check.check(Path("."), REPO, NOW, "https://slack.example", policy), out.getvalue()

    def test_nothing_is_notified_when_nothing_is_missing(self):
        self.gh.merged, self.gh.open = [3], [7]
        self.gh.comments = {3: [verdict(merge_report.render_merged(COMMIT, "주석과 테스트 이름만 바뀜", True))]}
        self.assertEqual(self.run_check(), (True, ""))
        self.assertEqual((self.sent, self.gh.writes), ([], []))

    def test_search_covers_merges_from_seven_days_to_one_hour_ago(self):
        self.run_check()
        self.assertEqual(self.gh.searches, [f"search=repo:{REPO} is:pr is:merged merged:2026-12-03T12:00:00Z..2026-12-10T11:00:00Z"])

    def test_merge_without_notified_record_is_compared_and_notified_again(self):
        self.gh.merged = [3]
        for name, comments in [
            ("코멘트가 없음", []),
            ("병합 전의 코멘트", [target(ago(hours=2))]),
            ("알림이 실패함", [verdict(merge_report.render_merged(COMMIT, "주석과 테스트 이름만 바뀜", False))]),
            ("다른 계정의 코멘트", [verdict(merge_report.render_merged(COMMIT, "주석과 테스트 이름만 바뀜", True), login="stranger")]),
        ]:
            with self.subTest(name):
                self.sent.clear()
                self.gh.writes.clear()
                self.gh.comments = {3: comments}
                self.assertTrue(self.run_check()[0])
                self.assertEqual(self.sent, [
                    f"PR #3을 자동으로 병합함: docs: 주석 정리\n주석과 테스트 이름만 바뀜 (커밋 {COMMIT[:7]})\nhttps://github.com/{REPO}/pull/3"
                ])
                [(_, body)] = self.gh.writes
                self.assertTrue(merge_report.is_notified(verdict(body)))

    def test_code_found_in_merged_commit_is_a_failure(self):
        self.gh.merged, self.changed_files = [3], 1
        self.assertFalse(self.run_check()[0])
        self.assertIn("직접 확인해야 함", self.sent[0])

    def test_pull_request_left_unmerged_is_notified(self):
        self.gh.open = [7, 8, 9]
        self.gh.comments = {
            7: [target(ago(hours=3, minutes=10))],
            8: [target(ago(minutes=59))],
            9: [verdict(merge_report.render("observe", "a" * 40, []), ago(hours=3))],
        }
        self.assertTrue(self.run_check()[0])
        self.assertEqual(self.sent, [f"PR #7이 자동 병합의 조건을 채웠지만 3시간 동안 병합되지 않음: https://github.com/{REPO}/pull/7"])

    def test_workflow_without_recent_success_is_notified(self):
        for name, succeeded_at, count in [("최근 성공", ago(hours=5), 0), ("오래된 성공", ago(hours=6), 1), ("성공이 없음", None, 1)]:
            with self.subTest(name):
                self.sent.clear()
                self.gh.succeeded_at = succeeded_at
                self.assertTrue(self.run_check()[0])
                self.assertEqual(len(self.sent), count)

    def test_unsent_notification_is_a_failure(self):
        self.slack_works = False
        for name, merged, succeeded_at in [("병합의 알림", [3], ago(minutes=30)), ("찾은 것의 알림", [], None)]:
            with self.subTest(name):
                self.gh.merged, self.gh.succeeded_at = merged, succeeded_at
                self.assertFalse(self.run_check()[0])

    def test_unreadable_item_does_not_stop_the_others(self):
        self.gh.open, self.gh.succeeded_at = [7, 8], None
        self.gh.comments = {8: [target(ago(hours=2))]}
        self.gh.unreadable = {"graphql", f"repos/{REPO}/issues/7/comments"}
        succeeded, out = self.run_check()
        self.assertFalse(succeeded)
        self.assertEqual(len(self.sent[0].split("\n")), 2)
        self.assertIn("자동으로 병합한 PR: 확인하지 못함", out)
        self.assertIn("PR #7: 확인하지 못함", out)

    def test_unreadable_policy_does_not_stop_the_others(self):
        self.gh.merged, self.gh.succeeded_at = [3], None
        succeeded, out = self.run_check(Path("없는-정책.json"))
        self.assertFalse(succeeded)
        self.assertIn("PR #3: 확인하지 못함", out)
        self.assertEqual(self.sent, [f"자동 병합 워크플로가 6시간 넘게 성공하지 않음: https://github.com/{REPO}/actions/workflows/merge-policy.yml"])
        self.assertEqual(self.gh.writes, [])

    def test_missing_address_stops(self):
        with mock.patch.dict(os.environ, {"SLACK_WEBHOOK_URL": ""}), contextlib.redirect_stderr(io.StringIO()):
            self.assertEqual(merge_check.main(["--repo", REPO]), 2)


class WorkflowTests(unittest.TestCase):
    CHECK = job(WORKFLOW, "check")

    def test_environment_is_used_only_after_registration(self):
        self.assertEqual(value(self.CHECK, "if"), "${{ vars.LOOP_APP_CLIENT_ID != '' }}")
        self.assertEqual(value(self.CHECK, "environment"), "loop")

    def test_runs_do_not_overlap(self):
        self.assertEqual(mapping(WORKFLOW, "concurrency"), {"group": "merge-check", "cancel-in-progress": "false"})

    def test_cannot_merge(self):
        self.assertEqual(mapping(self.CHECK, "permissions"), {"contents": "read", "actions": "read", "pull-requests": "write"})
        self.assertNotIn("LOOP_APP_PRIVATE_KEY", "\n".join(WORKFLOW))

    def test_script_comes_from_main_without_credentials(self):
        inputs = mapping(self.CHECK, "with")
        self.assertEqual((inputs["ref"], inputs["persist-credentials"]), ("main", "false"))
        self.assertEqual([text for _, text in run_lines(self.CHECK)], ['run: python3 scripts/harness/merge_check.py --repo "$REPO"'])


if __name__ == "__main__":
    unittest.main()
