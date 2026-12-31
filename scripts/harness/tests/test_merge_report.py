from __future__ import annotations

import contextlib
import io
import json
import os
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import helpers

import github_api
import merge_policy
import merge_report
from _utils import HarnessError
from merge_policy import Judgement
from review_fakes import AUTHOR, comment
from workflow_steps import job, mapping, run_lines

REPO = f"{AUTHOR}/kachi"
WORKFLOW = (helpers.SCRIPTS_DIR.parents[1] / ".github" / "workflows" / "merge-policy.yml").read_text(encoding="utf-8").splitlines()


def pull(number=7, sha="a" * 40, draft=False, state="open"):
    return {
        "number": number, "state": state, "draft": draft, "title": "docs: 주석 수정", "body": "본문",
        "user": {"login": AUTHOR}, "base": {"ref": "main"}, "head": {"sha": sha, "repo": {"full_name": REPO}},
    }


class FakeGitHub:
    """github_api.gh 자리에 끼워 PR 목록과 코멘트를 돌려주고 쓴 코멘트를 기록하는 대역."""

    def __init__(self, pulls, comments=()):
        self.pulls, self.comments = pulls, list(comments)
        self.writes: list[tuple[str, str, str]] = []

    def __call__(self, path, *args, stdin=None, check=True):
        if stdin is not None:
            self.writes.append((path, args[1], json.loads(stdin)["body"]))
            return ""
        if path == f"repos/{REPO}/pulls?state=open&per_page=100":
            return "\n".join(str(item["number"]) for item in self.pulls)
        for item in self.pulls:
            if path == f"repos/{REPO}/pulls/{item['number']}":
                return json.dumps(item)
        if path == f"repos/{REPO}/git/ref/heads/main":
            return json.dumps({"object": {"sha": "m" * 40}})
        if path.endswith("/comments"):
            return "\n".join(json.dumps(item) for item in self.comments)
        raise AssertionError(f"모르는 호출 {path}")


class ReportTests(unittest.TestCase):
    CLEAN = Judgement([], rewords_only=True)
    WAITING = Judgement(["통과하지 않은 검사: e2e"], rewords_only=True)
    CODE = Judgement(["주석과 테스트 이름 말고도 바뀐 파일 1개"], rewords_only=False)
    DRAFT = Judgement(["열린 ready PR이 아님"], rewords_only=False)

    def run_main(self, gh, judgements, mode="observe"):
        with tempfile.TemporaryDirectory() as folder:
            policy = Path(folder) / "policy.json"
            policy.write_text(json.dumps({"kinds": [{"id": merge_policy.KIND, "mode": mode}]}), encoding="utf-8")
            out = io.StringIO()
            with (
                mock.patch.object(github_api, "gh", gh),
                mock.patch.object(merge_policy, "judge", side_effect=judgements),
                contextlib.redirect_stdout(out),
                contextlib.redirect_stderr(out),
            ):
                return merge_report.main(["--repo", REPO, "--policy", str(policy)]), out.getvalue()

    def body(self, judgement, mode="observe"):
        gh = FakeGitHub([pull()])
        self.assertEqual(self.run_main(gh, [judgement], mode)[0], 0)
        [(path, method, body)] = gh.writes
        self.assertEqual((path, method), (f"repos/{REPO}/issues/7/comments", "POST"))
        return body

    def test_wording_pull_request_gets_decision(self):
        for name, judgement, mode, expected in [
            ("조건을 채움", self.CLEAN, "observe", "### 자동 병합: 조건을 채움"),
            ("켜짐", self.CLEAN, "active", "### 자동 병합: 대상"),
            ("꺼짐", self.CLEAN, "off", "자동 병합의 종류가 꺼져 있다"),
            ("조건을 못 채움", self.WAITING, "observe", "- 통과하지 않은 검사: e2e"),
        ]:
            with self.subTest(name):
                body = self.body(judgement, mode)
                self.assertTrue(body.startswith(merge_report.MARKER))
                self.assertIn(expected, body)

    def test_reason_for_not_merging_is_told(self):
        for halt, mode, expected in [
            ("", "observe", "정책의 `mode`가 `observe`라"),
            ("true", "observe", "정책의 `mode`가 `observe`라"),
            ("true", "active", "저장소 변수 `LOOP_MERGE_HALT`로"),
        ]:
            with self.subTest(halt=halt, mode=mode), mock.patch.dict(os.environ, {"LOOP_MERGE_HALT": halt}):
                self.assertIn(expected, self.body(self.CLEAN, mode))

    def test_other_pull_request_gets_no_comment(self):
        for judgement in (self.CODE, self.DRAFT):
            with self.subTest(judgement):
                gh = FakeGitHub([pull()])
                code, out = self.run_main(gh, [judgement])
                self.assertEqual((code, gh.writes), (0, []))
                self.assertIn(f"PR #7: user / {judgement.reasons[0]}", out)

    def test_existing_comment_is_changed_only_when_decision_changes(self):
        # GitHub이 본문 끝의 줄바꿈을 지운 코멘트
        written = comment(50, github_api.BOT_LOGIN, self.body(self.WAITING).rstrip("\n"))
        for name, judgement, expected in [
            ("같은 판정", self.WAITING, None),
            ("조건을 채움", self.CLEAN, "### 자동 병합: 조건을 채움"),
            ("코드가 더해짐", self.CODE, "- 주석과 테스트 이름 말고도 바뀐 파일 1개"),
            ("draft로 되돌림", self.DRAFT, "- 열린 ready PR이 아님"),
        ]:
            with self.subTest(name):
                gh = FakeGitHub([pull()], [written])
                self.run_main(gh, [judgement])
                self.assertEqual([(path, method) for path, method, _ in gh.writes], [(f"repos/{REPO}/issues/comments/50", "PATCH")] if expected else [])
                if expected:
                    self.assertIn(expected, gh.writes[0][2])

    def test_comment_of_another_account_is_not_changed(self):
        gh = FakeGitHub([pull()], [comment(50, "someone", merge_report.MARKER)])
        self.run_main(gh, [self.CLEAN])
        self.assertEqual([method for _, method, _ in gh.writes], ["POST"])

    def test_pull_request_merged_after_listing_is_skipped(self):
        written = comment(50, github_api.BOT_LOGIN, self.body(self.CLEAN))
        gh = FakeGitHub([pull(state="closed")], [written])
        self.assertEqual(self.run_main(gh, []), (0, "PR #7: 이미 닫힘\n"))
        self.assertEqual(gh.writes, [])

    def test_failure_does_not_stop_other_pull_requests(self):
        gh = FakeGitHub([pull(7), pull(8)])
        code, out = self.run_main(gh, [HarnessError("git 실패"), self.CLEAN])
        self.assertEqual(code, 1)
        self.assertIn("PR #7: 판정하거나 코멘트를 쓰지 못함: git 실패", out)
        self.assertEqual([path for path, _, _ in gh.writes], [f"repos/{REPO}/issues/8/comments"])

    def test_mergeable_pull_requests_are_given_to_merge_job(self):
        for name, mode, halt, expected in [
            ("켜짐", "active", "", "mergeable=7 9\n"), ("켜지 않음", "observe", "", "mergeable=\n"), ("중지", "active", "true", "mergeable=\n"),
        ]:
            with self.subTest(name), tempfile.TemporaryDirectory() as folder:
                output = Path(folder) / "output"
                with mock.patch.dict(os.environ, {"GITHUB_OUTPUT": str(output), "LOOP_MERGE_HALT": halt}):
                    self.run_main(FakeGitHub([pull(7), pull(8), pull(9)]), [self.CLEAN, self.WAITING, self.CLEAN], mode)
                self.assertEqual(output.read_text(encoding="utf-8"), expected)

    def test_unreadable_list_is_not_a_success(self):
        def gh(*args, stdin=None, check=True):
            raise RuntimeError("API 오류")

        self.assertEqual(self.run_main(gh, [])[0], 2)


class WorkflowTests(unittest.TestCase):
    def test_runs_after_every_workflow_that_changes_the_decision(self):
        text = "\n".join(WORKFLOW)
        self.assertIn("workflows: [ci, pr-review]\n    types: [completed]", text)
        for name in ("ci", "pr-review"):
            lines = (helpers.SCRIPTS_DIR.parents[1] / ".github" / "workflows" / f"{name}.yml").read_text(encoding="utf-8").splitlines()
            self.assertIn(f"name: {name}", lines)

    def test_script_comes_from_main_without_credentials(self):
        report = job(WORKFLOW, "report")
        inputs = mapping(report, "with")
        self.assertEqual((inputs["ref"], inputs["fetch-depth"], inputs["persist-credentials"]), ("main", "0", "false"))
        self.assertEqual([text for _, text in run_lines(report)], ['run: python3 scripts/harness/merge_report.py --repo "$REPO"'])

    def test_token_cannot_change_contents(self):
        self.assertEqual(mapping(job(WORKFLOW, "report"), "permissions"), {"contents": "read", "checks": "read", "issues": "read", "pull-requests": "write"})
        self.assertIn("permissions: {}", WORKFLOW)


if __name__ == "__main__":
    unittest.main()
