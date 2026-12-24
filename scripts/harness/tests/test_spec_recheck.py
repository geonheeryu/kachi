from __future__ import annotations

import contextlib
import io
import json
import re
import unittest
from unittest import mock

import helpers  # noqa: F401  스크립트 디렉터리를 import 경로에 넣는다

import issue_check
import spec_recheck
from workflow_steps import job, mapping, run_lines, value

REPO, PARENT = "o/r", 55
WORKFLOWS = helpers.SCRIPTS_DIR.parents[1] / ".github" / "workflows"


def pull(number: int, body: str = f"Refs #{PARENT}\n", repo: str | None = REPO) -> dict:
    return {"number": number, "body": body, "sha": f"sha{number}", "repo": repo}


class FakeGh:
    """github_api.gh 자리에 끼운다. runs의 값은 읽을 때마다 하나씩 쓰는 실행 목록이고 마지막 것은 계속 쓴다."""

    def __init__(self, pulls: list[dict], runs: dict[str, list[list[dict]]]):
        self.pulls, self.runs = pulls, runs
        self.fails: tuple[str, ...] = ()
        self.writes: list[tuple[str, ...]] = []

    def __call__(self, path: str, *args: str, stdin=None, check=True) -> str:
        if any(part in path for part in self.fails):
            raise RuntimeError("API 오류")
        if path.startswith(f"repos/{REPO}/pulls?state=open"):
            return "\n".join(json.dumps(item) for item in self.pulls)
        if matched := re.fullmatch(rf"repos/{REPO}/actions/workflows/spec-check\.yml/runs\?event=pull_request&head_sha=(\w+)&per_page=100", path):
            answers = self.runs[matched.group(1)]
            return json.dumps({"workflow_runs": answers.pop(0) if len(answers) > 1 else answers[0]})
        if path.endswith("/rerun"):
            self.writes.append((path, *args))
            return ""
        raise AssertionError(f"모르는 호출 {path}")


def run(run_id: int, status: str = "completed") -> dict:
    return {"id": run_id, "status": status}


class RecheckTests(unittest.TestCase):
    def recheck(self, gh: FakeGh, clock: list[float] | None = None) -> tuple[int, str]:
        out = io.StringIO()
        times = iter(clock) if clock else None
        with (
            mock.patch.object(spec_recheck.github_api, "gh", gh),
            mock.patch.object(spec_recheck.time, "sleep") as self.sleep,
            mock.patch.object(spec_recheck.time, "monotonic", (lambda: next(times)) if times else (lambda: 0.0)),
            contextlib.redirect_stdout(out),
            contextlib.redirect_stderr(out),
        ):
            return spec_recheck.main(["--repo", REPO, "--issue", str(PARENT)]), out.getvalue()

    def rerun(self, *run_ids: int) -> list[tuple[str, ...]]:
        return [(f"repos/{REPO}/actions/runs/{run_id}/rerun", "-X", "POST") for run_id in run_ids]

    def test_only_open_pulls_of_the_parent_run_again(self):
        gh = FakeGh(
            [pull(1), pull(2, "Closes #7\n"), pull(3, "이슈 줄 없음"), pull(4, repo="fork/r"), pull(5, repo=None), pull(6, "- closes #55\r\n")],
            {"sha1": [[run(10)]], "sha6": [[run(60)]]},
        )
        self.assertEqual(self.recheck(gh)[0], 0)
        self.assertEqual(gh.writes, self.rerun(10, 60))
        self.sleep.assert_not_called()

    def test_pull_with_an_empty_body_is_skipped(self):
        gh = FakeGh([{**pull(1), "body": None}], {})
        self.assertEqual(self.recheck(gh), (0, "#55을 가리키는 열린 PR이 없다\n"))

    def test_latest_run_is_chosen(self):
        gh = FakeGh([pull(1)], {"sha1": [[run(11), run(13), run(12)]]})
        self.recheck(gh)
        self.assertEqual(gh.writes, self.rerun(13))

    def test_running_one_is_run_again_after_it_ends(self):
        gh = FakeGh([pull(1), pull(2)], {"sha1": [[run(10, "in_progress")], [run(10, "queued")], [run(10)]], "sha2": [[run(20)]]})
        self.assertEqual(self.recheck(gh)[0], 0)
        self.assertEqual(gh.writes, self.rerun(20, 10))
        self.assertEqual(self.sleep.call_count, 2)

    def test_run_that_appears_while_waiting_is_the_one_run_again(self):
        gh = FakeGh([pull(1)], {"sha1": [[run(10, "in_progress")], [run(10), run(11)]]})
        self.recheck(gh)
        self.assertEqual(gh.writes, self.rerun(11))

    def test_wait_ends_at_the_limit(self):
        gh = FakeGh([pull(1), pull(2)], {"sha1": [[run(10, "in_progress")]], "sha2": [[run(20)]]})
        code, out = self.recheck(gh, clock=[0.0, 1.0, float(spec_recheck.WAIT_SECONDS)])
        self.assertEqual((code, gh.writes, self.sleep.call_count), (1, self.rerun(20), 1))
        self.assertIn("PR #1: 돌고 있는 실행이", out)

    def test_pull_without_a_run_is_not_a_failure(self):
        gh = FakeGh([pull(1)], {"sha1": [[]]})
        code, out = self.recheck(gh)
        self.assertEqual((code, gh.writes), (0, []))
        self.assertIn("PR #1: spec-check 실행이 없어", out)

    def test_one_failure_does_not_stop_the_others(self):
        gh = FakeGh([pull(1), pull(2)], {"sha1": [[run(10)]], "sha2": [[run(20)]]})
        gh.fails = ("runs/10/rerun",)
        code, out = self.recheck(gh)
        self.assertEqual((code, gh.writes), (1, self.rerun(20)))
        self.assertIn("PR #1: 다시 돌리지 못했다. PR 본문을 고치거나 push하면 새 실행이 생긴다", out)

    def test_unreadable_pull_list_ends_with_exit_2(self):
        gh = FakeGh([], {})
        gh.fails = ("pulls?",)
        self.assertEqual(self.recheck(gh)[0], 2)


class WorkflowTests(unittest.TestCase):
    """이슈와 코멘트 이벤트의 워크플로는 병합 전에 돌지 않으므로 파일의 글로 조건을 본다."""

    def setUp(self):
        self.check, self.recheck = (
            (WORKFLOWS / name).read_text(encoding="utf-8").split("\n") for name in ("spec-check.yml", "spec-recheck.yml")
        )

    def test_runs_when_the_pull_request_or_the_parent_changes(self):
        self.assertEqual(mapping(self.check, "pull_request"), {"types": "[opened, synchronize, reopened, edited]"})
        self.assertEqual(mapping(self.recheck, "issues", depth=2), {"types": "[edited, labeled, unlabeled]"})
        self.assertEqual(mapping(self.recheck, "issue_comment"), {"types": "[created, edited, deleted]"})

    def test_only_the_recheck_job_can_write_and_only_actions(self):
        for lines, name, expected in (
            (self.check, "spec-check", {"contents": "read", "issues": "read", "pull-requests": "read"}),
            (self.recheck, "recheck", {"contents": "read", "pull-requests": "read", "actions": "write"}),
        ):
            with self.subTest(name):
                self.assertEqual(value(lines, "permissions"), "{}")
                self.assertEqual(mapping(job(lines, name), "permissions"), expected)

    def test_newer_run_cancels_only_the_same_head_or_the_same_parent(self):
        event = "github.event.pull_request"
        self.assertEqual(
            mapping(job(self.check, "spec-check"), "concurrency"),
            {"group": f"spec-check-${{{{ {event}.number }}}}-${{{{ {event}.head.sha }}}}", "cancel-in-progress": "true"},
        )
        self.assertEqual(
            mapping(job(self.recheck, "recheck"), "concurrency"),
            {"group": "spec-recheck-${{ github.event.issue.number }}", "cancel-in-progress": "true"},
        )

    def test_scripts_come_from_main_without_credentials(self):
        for lines in (self.check, self.recheck):
            inputs = mapping(lines, "with")
            self.assertEqual((inputs["ref"], inputs["persist-credentials"]), ("main", "false"))

    def test_commands_take_values_only_from_env(self):
        self.assertEqual([text for _, text in run_lines(self.check)], ['run: python3 scripts/harness/spec_check.py --repo "$REPO" --pr "$PR"'])
        self.assertEqual([text for _, text in run_lines(self.recheck)], ['run: python3 scripts/harness/spec_recheck.py --repo "$REPO" --issue "$ISSUE"'])
        self.assertEqual(mapping(self.recheck, "env")["ISSUE"], "${{ github.event.issue.number }}")

    def test_fork_pull_requests_are_skipped(self):
        self.assertEqual(value(self.check, "if"), "github.event.pull_request.head.repo.full_name == github.repository")

    def test_recheck_takes_changes_of_a_parent_and_its_trusted_stage_comments(self):
        text = "\n".join(self.recheck)
        condition = " ".join(text.split("if: >-\n", 1)[1].split("runs-on:", 1)[0].split())
        trusted = json.dumps(issue_check.load_rules(issue_check.DEFAULT_RULES)["trustedAuthorAssociations"], separators=(",", ":"))
        self.assertEqual(
            condition,
            "github.event.issue.pull_request == null && (github.event.label.name == 'kind:parent'"
            " || (contains(github.event.issue.labels.*.name, 'kind:parent')"
            " && ((github.event_name == 'issues' && github.event.action == 'edited')"
            f" || (contains(fromJSON('{trusted}'), github.event.comment.author_association)"
            " && (startsWith(github.event.comment.body, '<!-- stage-') || startsWith(github.event.changes.body.from, '<!-- stage-'))))))",
        )
        self.assertTrue(issue_check.STAGE_SPEC_MARKER.startswith("<!-- stage-"))

    def test_run_again_names_the_check_workflow(self):
        self.assertTrue((WORKFLOWS / spec_recheck.WORKFLOW).is_file())


if __name__ == "__main__":
    unittest.main()
