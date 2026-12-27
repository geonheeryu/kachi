from __future__ import annotations

import contextlib
import io
import json
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import github_api
import merge_policy
import pr_risk
from _utils import HarnessError
from helpers import Repo, git, head
from review_bot.stage1 import stage1_result
from review_bot.state import MARKER, hidden_state
from review_fakes import AUTHOR, HEAD, comment, stage1_comment

REPO = f"{AUTHOR}/kachi"
CODE = "app/src/main/kotlin/A.kt"
ARCHITECTURE = "app/src/test/kotlin/architecture/ArchitectureTest.kt"
RULES = {"default": "low", "rules": [{"id": "guard", "tier": "review-guard", "reason": "판정 기준", "paths": ["**/architecture/**"]}]}
E2E_RUN = {"id": 3, "name": "e2e", "conclusion": "success", "app": "github-actions"}
PASSED_RUNS = [
    {"id": 1, "name": "harness", "conclusion": "success", "app": "github-actions"},
    {"id": 2, "name": "test", "conclusion": "success", "app": "github-actions"},
    E2E_RUN,
]


def pull(**changes):
    info = {
        "state": "open", "draft": False, "title": "docs: 주석 수정", "body": "본문",
        "user": {"login": AUTHOR}, "base": {"ref": "main"}, "head": {"sha": HEAD, "repo": {"full_name": REPO}},
    }
    return {**info, **changes}


def summary(sha=HEAD, **changes):
    state = {
        "round": 1, "sha": sha, "seen": 0, "pre_existing": [], "verdict": "통과", "stage1": stage1_result(1),
        "counts": {}, "rejected": [], "version": "0" * 16, "findings": [],
    }
    return comment(100, github_api.BOT_LOGIN, f"{MARKER}\n요약\n{hidden_state({**state, **changes})}")


class FakeGitHub:
    """github_api.gh 자리에 끼워 PR 하나의 정보를 경로별로 돌려주는 대역."""

    def __init__(self, info, main, runs=PASSED_RUNS, comments=(), inlines=(), reviews=()):
        self.info = info
        self.pages = {"/check-runs": runs, "/issues/7/comments": comments, "/pulls/7/comments": inlines, "/pulls/7/reviews": reviews}
        self.main = main

    def __call__(self, *args, stdin=None, check=True):
        path = args[0]
        if path == f"repos/{REPO}/pulls/7":
            return json.dumps(self.info)
        if path == f"repos/{REPO}/git/ref/heads/main":
            return json.dumps({"object": {"sha": self.main}})
        items = next(items for end, items in self.pages.items() if path.endswith(end))
        return "\n".join(json.dumps(item) for item in items)


class PolicyFileTests(unittest.TestCase):
    def load(self, kinds):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "merge-policy.json"
            path.write_text(json.dumps({"kinds": kinds}), encoding="utf-8")
            return merge_policy.load_mode(path)

    def test_repository_policy_is_readable(self):
        self.assertIn(merge_policy.load_mode(merge_policy.AGENTS_DIR / "merge-policy.json"), merge_policy.MODES)

    def test_unknown_kind_or_mode_is_rejected(self):
        known = {"id": merge_policy.KIND, "mode": "active"}
        self.assertEqual(self.load([known]), "active")
        for name, kinds in {
            "모르는 종류": [known, {"id": "docs", "mode": "active"}],
            "종류 없음": [],
            "모르는 상태": [{"id": merge_policy.KIND, "mode": "on"}],
        }.items():
            with self.subTest(name), self.assertRaises(ValueError):
                self.load(kinds)

    def test_decision_follows_mode(self):
        for mode, reasons, expected in [
            ("active", [], "merge"), ("observe", [], "observe"), ("off", [], "user"),
            ("active", ["사유"], "user"), ("observe", ["사유"], "user"),
        ]:
            with self.subTest(mode=mode, reasons=reasons):
                self.assertEqual(merge_policy.decide(mode, reasons), expected)


class PullReasonTests(unittest.TestCase):
    def test_owner_pull_request_to_main_has_no_reason(self):
        self.assertEqual(merge_policy.pull_reasons(REPO, pull()), [])

    def test_each_broken_condition_is_reported(self):
        fork = {"sha": HEAD, "repo": {"full_name": "someone/kachi"}}
        for name, changes, reason in [
            ("닫힘", {"state": "closed"}, "열린 ready PR이 아님"),
            ("draft", {"draft": True}, "열린 ready PR이 아님"),
            ("쌓인 PR", {"base": {"ref": "feat/a"}}, "base가 main이 아님"),
            ("fork", {"head": fork}, "저장소 소유자가 이 저장소의 브랜치로 연 PR이 아님"),
            ("지워진 fork", {"head": {"sha": HEAD, "repo": None}}, "저장소 소유자가 이 저장소의 브랜치로 연 PR이 아님"),
            ("다른 작성자", {"user": {"login": "someone"}}, "저장소 소유자가 이 저장소의 브랜치로 연 PR이 아님"),
        ]:
            with self.subTest(name):
                self.assertEqual(merge_policy.pull_reasons(REPO, pull(**changes)), [reason])

    def test_skip_ci_marks_are_reported(self):
        for changes in (
            {"title": "docs: 주석 [skip ci]"}, {"body": "[CI SKIP]"}, {"body": "본문\n[no ci]"}, {"body": "[skip actions]"},
            {"body": "[actions skip]"}, {"body": "본문\n\nskip-checks: true"}, {"body": "본문\r\n\r\nskip-checks:true\r\n"},
        ):
            with self.subTest(changes):
                self.assertEqual(merge_policy.pull_reasons(REPO, pull(**changes)), ["제목이나 본문에 CI를 건너뛰는 표시가 있음"])

    def test_empty_body_is_readable(self):
        self.assertEqual(merge_policy.pull_reasons(REPO, pull(body=None)), [])


class CheckReasonTests(unittest.TestCase):
    def test_every_required_check_must_pass(self):
        self.assertEqual(merge_policy.check_reasons(PASSED_RUNS), [])
        self.assertEqual(merge_policy.check_reasons(PASSED_RUNS[:2]), ["통과하지 않은 검사: e2e"])
        for conclusion in ("failure", "skipped", "cancelled", "neutral", None):
            with self.subTest(conclusion):
                runs = [*PASSED_RUNS[:2], {**E2E_RUN, "conclusion": conclusion}]
                self.assertEqual(merge_policy.check_reasons(runs), ["통과하지 않은 검사: e2e"])

    def test_latest_run_decides(self):
        rerun = {**E2E_RUN, "id": 9, "conclusion": "failure"}
        self.assertEqual(merge_policy.check_reasons([rerun, *PASSED_RUNS]), ["통과하지 않은 검사: e2e"])
        self.assertEqual(merge_policy.check_reasons([{**rerun, "conclusion": "success"}, {**E2E_RUN, "conclusion": "failure"}, *PASSED_RUNS[:2]]), [])

    def test_check_of_another_app_is_ignored(self):
        other = {**E2E_RUN, "id": 9, "app": "someone"}
        self.assertEqual(merge_policy.check_reasons([*PASSED_RUNS[:2], other]), ["통과하지 않은 검사: e2e"])


class ReviewReasonTests(unittest.TestCase):
    def reasons(self, comments, inlines=(), reviews=()):
        return merge_policy.review_reasons(pull(), list(comments), list(inlines), list(reviews))

    def test_passed_review_has_no_reason(self):
        self.assertEqual(self.reasons([stage1_comment(HEAD), summary()], [github_api.BOT_LOGIN], [{"login": github_api.BOT_LOGIN, "state": "COMMENTED"}]), [])

    def test_verdict_of_another_commit_or_account_does_not_count(self):
        missing = ["검토 봇이 head 커밋의 판정을 내지 않음"]
        forged = {**summary(), "user": {"login": AUTHOR}}
        for name, comments in {
            "요약 없음": [], "옛 커밋": [summary(sha="1" * 40)], "미완료": [summary(incomplete=True)], "봇이 아닌 계정": [forged],
        }.items():
            with self.subTest(name):
                self.assertEqual(self.reasons(comments), missing)

    def test_bot_result_conditions(self):
        for name, comments, reason in [
            ("남은 지적", [summary(verdict="수정 필요")], "검토 봇의 판정이 통과가 아님"),
            ("1단 미확인 커밋", [summary(stage1=stage1_result(2, ["abc1234"]))], "1단 리뷰를 거치지 않았거나 확인하지 못한 커밋이 있음"),
            ("대조 실패", [summary(stage1=stage1_result(failed="까닭"))], "1단 리뷰를 거치지 않았거나 확인하지 못한 커밋이 있음"),
            ("읽지 않은 코멘트", [summary(seen=5), comment(200, AUTHOR, "잠깐")], "검토 봇이 읽지 않은 작성자 코멘트가 있음"),
        ]:
            with self.subTest(name):
                self.assertEqual(self.reasons(comments), [reason])

    def test_confirmation_items_and_people_stop_merge(self):
        needs = f"{merge_policy.NEEDS_CONFIRMATION}\n"
        settled = [comment(50, AUTHOR, f"{needs}확인 필요 없음"), summary(seen=50)]
        waiting = [comment(50, AUTHOR, f"{needs}## 확인 필요 1건\n\n### 1. 이름"), summary(seen=50)]
        self.assertEqual(self.reasons(settled), [])
        self.assertEqual(self.reasons(waiting), ["확인 필요 항목이 있음"])
        self.assertEqual(self.reasons([summary()], [AUTHOR]), ["검토 봇이 아닌 계정의 인라인 코멘트가 있음"])

    def test_latest_review_of_each_account_decides(self):
        def review(*states):
            return [{"login": AUTHOR, "state": state} for state in states]

        changes = ["변경을 요청한 리뷰가 있음"]
        for states, expected in [
            (("CHANGES_REQUESTED",), changes), (("CHANGES_REQUESTED", "COMMENTED"), changes),
            (("CHANGES_REQUESTED", "APPROVED"), []), (("CHANGES_REQUESTED", "DISMISSED"), []),
        ]:
            with self.subTest(states):
                self.assertEqual(self.reasons([summary()], [], review(*states)), expected)


class MainTests(unittest.TestCase):
    """원격이 있는 임시 저장소에서 PR 하나를 처음부터 끝까지 판정한다."""

    def setUp(self):
        self.origin = Repo()
        self.addCleanup(self.origin.cleanup)
        self.origin.write(CODE, "// a\nfun a() = 1\n\nfun b() = 1\n\nfun c() = 1\n")
        self.origin.write(ARCHITECTURE, "// a\nclass ArchitectureTest\n")
        self.origin.commit("코드")
        git("config", "uploadpack.allowAnySHA1InWant", "true", cwd=self.origin.root)
        self.files = tempfile.TemporaryDirectory()
        self.addCleanup(self.files.cleanup)
        self.clone = Path(self.files.name) / "clone"
        git("clone", "-q", str(self.origin.root), str(self.clone), cwd=self.origin.root)

    def branch(self, files):
        git("switch", "-q", "-c", "pr", cwd=self.origin.root)
        for path, text in files.items():
            self.origin.write(path, text)
        sha = self.origin.commit("PR")
        git("switch", "-q", "main", cwd=self.origin.root)
        return sha

    def run_main(self, sha, mode="active", **pages):
        policy, rules = Path(self.files.name) / "policy.json", Path(self.files.name) / "rules.json"
        policy.write_text(json.dumps({"kinds": [{"id": merge_policy.KIND, "mode": mode}]}), encoding="utf-8")
        rules.write_text(json.dumps(RULES), encoding="utf-8")
        info = pull(head={"sha": sha, "repo": {"full_name": REPO}})
        gh = FakeGitHub(info, head(self.origin), **{"comments": [summary(sha=sha)], **pages})
        out, err = io.StringIO(), io.StringIO()
        with mock.patch.object(github_api, "gh", gh), contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            code = merge_policy.main([
                "--repo", REPO, "--pr", "7", "--root", str(self.clone), "--policy", str(policy), "--rules", str(rules),
            ])
        return code, out.getvalue().splitlines(), err.getvalue()

    def test_wording_change_is_merged_only_when_active(self):
        sha = self.branch({CODE: "// b\nfun a() = 1\n\nfun b() = 1\n\nfun c() = 1\n"})
        self.assertEqual(self.run_main(sha), (0, ["decision=merge"], ""))
        self.assertEqual(self.run_main(sha, mode="observe"), (0, ["decision=observe"], ""))
        self.assertEqual(self.run_main(sha, mode="off"), (0, ["decision=user", "종류가 꺼져 있음"], ""))

    def test_code_change_is_left_to_user(self):
        sha = self.branch({CODE: "// b\nfun a() = 2\n\nfun b() = 1\n\nfun c() = 1\n"})
        self.assertEqual(self.run_main(sha), (0, ["decision=user", "주석과 테스트 이름 말고도 바뀐 파일 1개"], ""))

    def test_architecture_test_comment_is_left_to_user(self):
        sha = self.branch({ARCHITECTURE: "// b\nclass ArchitectureTest\n"})
        self.assertEqual(self.run_main(sha), (0, ["decision=user", "review-guard 파일 1개"], ""))

    def test_result_is_compared_with_latest_main(self):
        # PR은 옛 main의 주석만 고쳤고, 그 뒤 main이 같은 파일의 코드를 바꾼 상태
        sha = self.branch({CODE: "// b\nfun a() = 1\n\nfun b() = 1\n\nfun c() = 1\n"})
        self.origin.write(CODE, "// a\nfun a() = 1\n\nfun b() = 1\n\nfun c() = 3\n")
        self.origin.commit("main의 코드 변경")
        self.assertEqual(self.run_main(sha), (0, ["decision=merge"], ""))

    def test_conflict_and_already_merged_change_are_left_to_user(self):
        text = "// b\nfun a() = 1\n\nfun b() = 1\n\nfun c() = 1\n"
        sha = self.branch({CODE: text})
        self.origin.write(CODE, text)
        self.origin.commit("같은 변경")
        self.assertEqual(self.run_main(sha), (0, ["decision=user", "바뀐 파일이 없음"], ""))
        self.origin.write(CODE, text.replace("// b", "// c"))
        self.origin.commit("다른 변경")
        self.assertEqual(self.run_main(sha), (0, ["decision=user", "`main`과 충돌함"], ""))

    def test_check_and_review_reasons_are_listed(self):
        sha = self.branch({CODE: "// b\nfun a() = 1\n\nfun b() = 1\n\nfun c() = 1\n"})
        code, lines, _ = self.run_main(sha, runs=PASSED_RUNS[1:], comments=[])
        self.assertEqual((code, lines), (0, ["decision=user", "통과하지 않은 검사: harness", "검토 봇이 head 커밋의 판정을 내지 않음"]))

    def test_failure_is_not_a_decision(self):
        sha = "f" * 40
        code, lines, err = self.run_main(sha)
        self.assertEqual((code, lines), (2, []))
        self.assertTrue(err.startswith("판정하지 못함: "), err)

    def test_judging_does_not_move_branches(self):
        sha = self.branch({CODE: "// b\nfun a() = 1\n\nfun b() = 1\n\nfun c() = 1\n"})
        before = git("for-each-ref", cwd=self.clone)
        self.run_main(sha)
        self.assertEqual(git("for-each-ref", cwd=self.clone), before)
        self.assertEqual(git("status", "--porcelain", cwd=self.clone), "")


if __name__ == "__main__":
    unittest.main()
