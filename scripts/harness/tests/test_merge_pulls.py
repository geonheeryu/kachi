from __future__ import annotations

import contextlib
import io
import json
import os
import tempfile
import threading
import unittest
from http.client import BadStatusLine
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path
from unittest import mock

import helpers

import github_api
import merge_policy
import merge_pulls
import merge_report
from _utils import HarnessError
from helpers import Repo, git, head
from merge_policy import Judgement
from review_fakes import AUTHOR, comment
from workflow_steps import job, mapping, run_lines, value

REPO = f"{AUTHOR}/kachi"
CODE = "app/src/main/kotlin/A.kt"
HEAD = "a" * 40
WORKFLOW = (helpers.SCRIPTS_DIR.parents[1] / ".github" / "workflows" / "merge-policy.yml").read_text(encoding="utf-8").splitlines()


class SlackServer:
    """받은 알림을 모으는 로컬 HTTP 서버."""

    def __init__(self):
        received, statuses = [], [200]

        class Handler(BaseHTTPRequestHandler):
            def do_POST(self):
                received.append(json.loads(self.rfile.read(int(self.headers["Content-Length"])))["text"])
                self.send_response(statuses[0])
                self.end_headers()

            def log_message(self, *args):
                pass

        self.received, self.statuses = received, statuses
        self.server = HTTPServer(("127.0.0.1", 0), Handler)
        self.url = f"http://127.0.0.1:{self.server.server_port}/services/secret-path"
        threading.Thread(target=self.server.serve_forever, daemon=True).start()

    def close(self):
        self.server.shutdown()
        self.server.server_close()


class FakeGitHub:
    """github_api.gh 자리에 끼워 병합 요청과 코멘트를 기록하는 대역. 병합하면 origin의 main에 squash 커밋을 만든다."""

    def __init__(self, origin, title="docs: 주석 <수정> & 정리", state="open"):
        self.origin, self.title, self.state = origin, title, state
        self.merges, self.writes = [], []
        self.before_merge = lambda: None
        self.refused = False
        self.lost_response = False
        self.failing_rechecks = 0
        self.merged_by = None
        self.failing_reads = 0

    def __call__(self, path, *args, stdin=None, check=True, token=None):
        if path == f"repos/{REPO}/pulls/7/merge":
            if self.refused:
                raise RuntimeError("gh api 실패: 405")
            self.merges.append((token, args[1], json.loads(stdin)))
            self.before_merge()
            self.origin.write(CODE, self.origin.root.joinpath(CODE).read_text(encoding="utf-8").replace("// a", "// b"))
            commit = self.origin.commit("병합")
            if self.lost_response:
                self.merged_by, self.failing_reads = "Bot", self.failing_rechecks
                raise RuntimeError("gh api 실패: 502")
            return json.dumps({"sha": commit, "merged": True})
        if stdin is not None:
            self.writes.append((path, args[1], json.loads(stdin)["body"]))
            return ""
        if path == f"repos/{REPO}/git/ref/heads/main":
            return json.dumps({"object": {"sha": head(self.origin)}})
        if path == f"repos/{REPO}/pulls/7":
            if self.failing_reads:
                self.failing_reads -= 1
                raise RuntimeError("gh api 실패: 502")
            return json.dumps({
                "number": 7, "state": self.state, "title": self.title, "body": "본문", "head": {"sha": HEAD},
                "merged": self.merged_by is not None, "merged_by": {"type": self.merged_by}, "merge_commit_sha": head(self.origin),
            })
        if path.startswith(f"repos/{REPO}/commits/"):
            parent = git("rev-parse", f"{path.rsplit('/', 1)[1]}^", cwd=self.origin.root).strip()
            return json.dumps({"parents": [{"sha": parent}]})
        if path == f"repos/{REPO}/issues/7/comments":
            return json.dumps(comment(50, github_api.BOT_LOGIN, merge_report.MARKER))
        raise AssertionError(f"모르는 호출 {path}")


class MergeTests(unittest.TestCase):
    CLEAN = Judgement([], rewords_only=True)

    def setUp(self):
        self.origin = Repo()
        self.addCleanup(self.origin.cleanup)
        self.origin.write(CODE, "// a\nfun a() = 1\n")
        self.origin.commit("코드")
        git("config", "uploadpack.allowAnySHA1InWant", "true", cwd=self.origin.root)
        self.files = tempfile.TemporaryDirectory()
        self.addCleanup(self.files.cleanup)
        self.clone = Path(self.files.name) / "clone"
        git("clone", "-q", str(self.origin.root), str(self.clone), cwd=self.origin.root)
        self.slack = SlackServer()
        self.addCleanup(self.slack.close)
        self.gh = FakeGitHub(self.origin)

    def run_main(self, judgement=CLEAN, mode="active", **environment):
        policy = Path(self.files.name) / "policy.json"
        policy.write_text(json.dumps({"kinds": [{"id": merge_policy.KIND, "mode": mode}]}), encoding="utf-8")
        out = io.StringIO()
        variables = {"MERGE_TOKEN": "app-token", "SLACK_WEBHOOK_URL": self.slack.url, "LOOP_MERGE_HALT": "", **environment}
        with (
            mock.patch.object(github_api, "gh", self.gh),
            mock.patch.object(merge_policy, "judge", side_effect=[judgement]),
            mock.patch.object(merge_pulls, "RECHECK_DELAYS_SECONDS", (0, 0)),
            mock.patch.dict(os.environ, variables),
            contextlib.redirect_stdout(out),
            contextlib.redirect_stderr(out),
        ):
            return merge_pulls.main(["--repo", REPO, "--root", str(self.clone), "--policy", str(policy), "7"]), out.getvalue()

    def test_merges_judged_commit_and_text_with_app_token(self):
        code, out = self.run_main()
        self.assertEqual(code, 0, out)
        self.assertEqual(self.gh.merges, [("app-token", "PUT", {
            "merge_method": "squash", "sha": HEAD, "commit_title": "docs: 주석 <수정> & 정리 (#7)", "commit_message": "본문",
        })])

    def test_merge_is_told_to_slack_and_written_to_pull_request(self):
        self.run_main()
        commit = head(self.origin)[:7]
        self.assertEqual(self.slack.received, [
            "PR #7을 자동으로 병합함: docs: 주석 &lt;수정&gt; &amp; 정리\n"
            f"주석과 테스트 이름만 바뀜 (커밋 {commit})\nhttps://github.com/{REPO}/pull/7"
        ])
        [(path, method, body)] = self.gh.writes
        self.assertEqual((path, method), (f"repos/{REPO}/issues/comments/50", "PATCH"))
        self.assertIn(f"커밋 {commit} · 주석과 테스트 이름만 바뀜 · Slack 알림을 보냄", body)

    def test_other_decisions_are_not_merged(self):
        for name, judgement, mode, environment in [
            ("그 사이 조건이 깨짐", Judgement(["사용자가 볼 코멘트가 있음"], rewords_only=True), "active", {}),
            ("켜지 않음", self.CLEAN, "observe", {}),
            ("중지", self.CLEAN, "active", {"LOOP_MERGE_HALT": "true"}),
        ]:
            with self.subTest(name):
                self.assertEqual(self.run_main(judgement, mode, **environment)[0], 0)
                self.assertEqual((self.gh.merges, self.gh.writes, self.slack.received), ([], [], []))

    def test_closed_pull_request_is_skipped(self):
        self.gh.state = "closed"
        self.assertEqual(self.run_main(), (0, "PR #7: 이미 닫힘\n"))
        self.assertEqual(self.gh.merges, [])

    def test_main_that_moved_during_merge_is_not_a_code_change(self):
        def move_main():
            self.origin.write("B.kt", "fun b() = 1\n")
            self.origin.commit("다른 PR의 병합")

        self.gh.before_merge = move_main
        self.assertEqual(self.run_main()[0], 0)

    def test_code_in_merged_commit_is_told_as_failure(self):
        self.gh.before_merge = lambda: self.origin.write("B.kt", "fun b() = 1\n")
        self.assertEqual(self.run_main()[0], 1)
        self.assertIn("주석과 테스트 이름 말고도 바뀐 파일이 1개 있음. 직접 확인해야 함", self.slack.received[0])

    def test_merge_is_told_even_if_comparison_fails(self):
        with mock.patch.object(merge_pulls, "changed_code", side_effect=HarnessError("git 실패")):
            self.assertEqual(self.run_main()[0], 1)
        self.assertIn("병합한 커밋을 다시 비교하지 못함", self.slack.received[0])

    def test_unsent_alarm_is_written_to_pull_request_without_address(self):
        self.slack.statuses[0] = 500
        code, out = self.run_main()
        self.assertEqual(code, 1)
        self.assertIn("Slack 알림을 보내지 못함", self.gh.writes[0][2])
        self.assertNotIn("secret-path", out + self.gh.writes[0][2])

    def test_wrong_address_is_not_printed(self):
        for number, address in enumerate(("secret-path", f"{self.slack.url} #채널", f"{self.slack.url}\nhttps://example.com")):
            with self.subTest(address):
                self.gh.writes.clear()
                self.origin.write(CODE, f"// a{number}\nfun a() = 1\n")
                self.origin.commit("코드")
                code, out = self.run_main(SLACK_WEBHOOK_URL=address)
                self.assertEqual(code, 1)
                self.assertIn("Slack 알림을 보내지 못함", self.gh.writes[0][2])
                self.assertNotIn("secret-path", out + self.gh.writes[0][2])

    def test_broken_slack_response_is_written_to_pull_request(self):
        with mock.patch.object(merge_pulls.urllib.request, "urlopen", side_effect=BadStatusLine("")):
            self.assertEqual(self.run_main()[0], 1)
        self.assertIn("Slack 알림을 보내지 못함", self.gh.writes[0][2])

    def test_merge_without_response_is_compared_and_told(self):
        # 첫 재확인도 실패
        self.gh.lost_response, self.gh.failing_rechecks = True, 1
        self.assertEqual(self.run_main()[0], 0)
        self.assertEqual((len(self.gh.merges), len(self.slack.received), len(self.gh.writes)), (1, 1, 1))

    def test_refused_merge_is_a_failure(self):
        self.gh.refused = True
        for name, merged_by in [("병합되지 않음", None), ("그 사이 사용자가 병합함", "User")]:
            with self.subTest(name):
                self.gh.merged_by = merged_by
                self.assertEqual(self.run_main()[0], 1)
                self.assertEqual((self.gh.writes, self.slack.received), ([], []))

    def test_missing_secret_stops_before_merge(self):
        for name in ("MERGE_TOKEN", "SLACK_WEBHOOK_URL"):
            with self.subTest(name):
                self.assertEqual(self.run_main(**{name: ""})[0], 2)
                self.assertEqual(self.gh.merges, [])


class WorkflowTests(unittest.TestCase):
    MERGE = job(WORKFLOW, "merge")

    def test_secrets_are_used_only_in_protected_environment(self):
        self.assertEqual(value(self.MERGE, "environment"), "loop")
        self.assertNotIn("secrets.", "\n".join(job(WORKFLOW, "report")))

    def test_runs_only_when_a_pull_request_can_be_merged(self):
        self.assertEqual(value(self.MERGE, "if"), "${{ !cancelled() && needs.report.outputs.mergeable != '' }}")
        self.assertEqual(mapping(job(WORKFLOW, "report"), "outputs"), {"mergeable": "${{ steps.report.outputs.mergeable }}"})

    def test_app_token_can_only_change_contents(self):
        permissions = [line.strip() for line in self.MERGE if line.strip().startswith("permission-")]
        self.assertEqual(permissions, ["permission-contents: write"])
        self.assertEqual(mapping(self.MERGE, "permissions"), {"contents": "read", "checks": "read", "issues": "read", "pull-requests": "write"})

    def test_script_comes_from_main_without_credentials(self):
        inputs = mapping(self.MERGE, "with")
        self.assertEqual((inputs["ref"], inputs["fetch-depth"], inputs["persist-credentials"]), ("main", "0", "false"))
        self.assertEqual([text for _, text in run_lines(self.MERGE)], ['run: python3 scripts/harness/merge_pulls.py --repo "$REPO" $PULLS'])


if __name__ == "__main__":
    unittest.main()
