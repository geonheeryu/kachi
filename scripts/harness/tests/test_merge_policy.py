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
from merge_policy import Judgement
from review_bot.findings import build_review
from review_bot.stage1 import stage1_result
from review_bot.state import MARKER, hidden_state
from review_bot.summary import render_summary
from review_fakes import AUTHOR, HEAD, comment, result, stage1_comment

REPO = f"{AUTHOR}/kachi"
CODE = "app/src/main/kotlin/A.kt"
ARCHITECTURE = "app/src/test/kotlin/architecture/ArchitectureTest.kt"
RULES = {"default": "low", "rules": [{"id": "guard", "tier": "review-guard", "reason": "판정 기준", "paths": ["**/architecture/**"]}]}
E2E_RUN = {"id": 3, "name": "e2e", "conclusion": "success", "app": "github-actions"}
PASSED_RUNS = [
    {**E2E_RUN, "id": 1, "name": "harness"},
    {**E2E_RUN, "id": 2, "name": "test"},
    E2E_RUN,
]


def pull(**changes):
    info = {
        "number": 7, "state": "open", "draft": False, "title": "docs: 주석 수정", "body": "본문",
        "user": {"login": AUTHOR}, "base": {"ref": "main"}, "head": {"sha": HEAD, "repo": {"full_name": REPO}},
    }
    return {**info, **changes}


def summary(sha=HEAD, headline=merge_policy.CLEAN_HEADLINE, text="", **changes):
    state = {
        "round": 1, "sha": sha, "seen": 0, "pre_existing": [], "verdict": "통과", "stage1": stage1_result(1),
        "counts": {}, "rejected": [], "version": "0" * 16, "findings": [],
    }
    body = f"{MARKER}\n{headline}\n1회차 · 검토 커밋 {sha[:7]}\n{text}\n{hidden_state({**state, **changes})}"
    return comment(100, github_api.BOT_LOGIN, body)


class FakeGitHub:
    """github_api.gh 자리에 끼워 PR 하나의 정보를 경로별로 돌려주는 대역."""

    def __init__(self, info, main, runs=PASSED_RUNS, comments=(), inlines=(), reviews=(), events=()):
        self.info = info
        self.pages = {
            "/check-runs": runs, "/issues/7/comments": comments, "/issues/7/timeline": events,
            "/pulls/7/comments": inlines, "/pulls/7/reviews": reviews,
        }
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
            "같은 종류 둘": [{**known, "mode": "off"}, known],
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
                self.assertEqual(merge_policy.text_reasons(pull(**changes)), ["제목이나 본문에 CI를 건너뛰는 표시가 있음"])

    def test_empty_body_is_readable(self):
        self.assertEqual(merge_policy.text_reasons(pull(body=None)), [])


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
    STAGE1 = ["1단의 마지막 회차가 지금 head를 통과시키지 않음"]
    MISSING = ["검토 봇이 지금 head의 판정을 내지 않음"]
    TO_READ = ["검토 봇의 요약에 사용자가 볼 것이 있음"]
    COMMENTED = ["사용자가 볼 코멘트가 있음"]

    def assert_reasons(self, expected, cases, stage1=stage1_comment(HEAD)):
        for name, comments in cases.items():
            with self.subTest(name):
                self.assertEqual(merge_policy.review_reasons(HEAD, [stage1, *comments], AUTHOR), expected)

    def test_clean_summary_has_no_reason(self):
        self.assert_reasons([], {"1단 결과와 요약": [summary()]})

    def test_last_stage1_round_must_pass(self):
        passed = stage1_comment("1" * 40, HEAD)
        body = passed["body"]
        for name, text, expected in [
            ("마지막 회차 통과", body.replace("통과", "수정 필요", 1), []),
            ("마지막 회차 수정 필요", "수정 필요".join(body.rsplit("통과", 1)), self.STAGE1),
            ("마지막 회차 차단", "차단".join(body.rsplit("통과", 1)), self.STAGE1),
            ("형식이 틀린 마지막 회차", f"{body}\n- round=3 end={HEAD} verdict=통과", self.STAGE1),
            ("마지막 회차가 다른 커밋을 통과시킴", body.replace(HEAD, "2" * 40), self.STAGE1),
            ("회차 없음", body.split("\n")[0], self.STAGE1),
        ]:
            self.assert_reasons(expected, {name: [summary()]}, stage1={**passed, "body": text})
        self.assert_reasons(self.STAGE1 + self.COMMENTED, {"다른 계정의 1단 결과": [summary()]}, stage1=stage1_comment(HEAD, login="someone"))

    def test_verdict_of_another_commit_or_account_does_not_count(self):
        forged = {**summary(), "user": {"login": AUTHOR}}
        self.assert_reasons(self.MISSING, {"요약 없음": [], "옛 커밋": [summary(sha="1" * 40)], "미완료": [summary(incomplete=True)]})
        self.assert_reasons(self.MISSING + self.COMMENTED, {"봇이 아닌 계정": [forged]})

    def test_everything_user_should_read_is_a_reason(self):
        passed = merge_policy.CLEAN_HEADLINE
        self.assert_reasons(self.TO_READ, {
            "지적": [summary(headline="### 봇 판정: 수정 필요 · P1 1", verdict="수정 필요")],
            "질문": [summary(headline=f"{passed} · 질문 1")],
            "소명": [summary(headline=f"{passed} · 소명됨 1")],
            "1단 미확인 커밋": [summary(headline=f"{passed} · 1단 미확인 커밋 1")],
            "적용하지 못한 지시": [summary(text="\n#### 적용하지 못한 저장소 지시\n- `app/REVIEW.md`")],
        })

    def test_real_summary_is_read(self):
        """요약의 형식이 바뀌면 실패한다."""
        question = {"ask": "TTL이 실제 정책과 같은가", "why": "정책을 찾지 못함"}
        for questions, expected in (([], []), ([question], self.TO_READ)):
            with self.subTest(questions):
                review = build_review({"bug": result(questions=questions)}, None, HEAD, {CODE}, stage1=stage1_result(1))
                self.assert_reasons(expected, {"요약": [{**summary(), "body": render_summary(review)}]})

    def test_open_comments_are_reasons(self):
        needs = merge_policy.NOTHING_TO_CONFIRM
        self.assert_reasons([], {
            "항목 없는 확인 필요": [comment(50, AUTHOR, needs), summary()],
            "줄바꿈이 다른 확인 필요": [comment(50, AUTHOR, needs.replace("\n", "\r\n") + "\r\n"), summary()],
        })
        self.assert_reasons(self.COMMENTED, {
            "확인 필요 항목": [comment(50, AUTHOR, needs.replace("확인 필요 없음", "## 확인 필요 1건\n\n### 1. 이름")), summary()],
            "확인 필요에 덧붙인 글": [comment(50, AUTHOR, f"{needs}\n병합하지 않는다"), summary()],
            "작성자": [comment(50, AUTHOR, "병합하지 않는다"), summary(seen=50)],
            "다른 계정": [comment(50, "someone", "질문"), summary()],
        })


class PeopleReasonTests(unittest.TestCase):
    def test_bot_comments_and_reviews_have_no_reason(self):
        self.assertEqual(merge_policy.people_reasons([github_api.BOT_LOGIN], [{"login": github_api.BOT_LOGIN, "state": "COMMENTED"}]), [])

    def test_inline_comment_of_person_is_a_reason(self):
        self.assertEqual(merge_policy.people_reasons([AUTHOR], []), ["검토 봇이 아닌 계정의 인라인 코멘트가 있음"])

    def test_open_review_of_person_is_a_reason(self):
        for state, expected in (("COMMENTED", 1), ("CHANGES_REQUESTED", 1), ("APPROVED", 0), ("DISMISSED", 0)):
            with self.subTest(state):
                reasons = merge_policy.people_reasons([], [{"login": AUTHOR, "state": state}])
                self.assertEqual(reasons, ["검토 봇이 아닌 계정의 리뷰가 있음"] * expected)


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
        self.rules = Path(self.files.name) / "rules.json"
        self.rules.write_text(json.dumps(RULES), encoding="utf-8")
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
        policy = Path(self.files.name) / "policy.json"
        policy.write_text(json.dumps({"kinds": [{"id": merge_policy.KIND, "mode": mode}]}), encoding="utf-8")
        info = pull(head={"sha": sha, "repo": {"full_name": REPO}})
        gh = FakeGitHub(info, head(self.origin), **{"comments": [stage1_comment(sha), summary(sha=sha)], **pages})
        out, err = io.StringIO(), io.StringIO()
        with mock.patch.object(github_api, "gh", gh), contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            code = merge_policy.main([
                "--repo", REPO, "--pr", "7", "--root", str(self.clone), "--policy", str(policy), "--rules", str(self.rules),
            ])
        decision, *commits = out.getvalue().splitlines()[:3] or [""]
        if code == 0:
            self.assertEqual(commits, [f"head={sha}", f"main={gh.main}"])
        return code, [decision, *out.getvalue().splitlines()[3:]], err.getvalue()

    def judge(self, sha, **changes):
        info = pull(head={"sha": sha, "repo": {"full_name": REPO}}, **changes)
        gh = FakeGitHub(info, head(self.origin), comments=[stage1_comment(sha), summary(sha=sha)])
        with mock.patch.object(github_api, "gh", gh):
            return merge_policy.judge(self.clone, REPO, info, gh.main, pr_risk.load_rules(self.rules)["rules"])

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

    def test_rewording_is_decided_by_changed_files_only(self):
        """다른 조건을 채우지 못해도 주석과 테스트 이름만 바꾼 PR로 센다."""
        wording = "// b\nfun a() = 1\n\nfun b() = 1\n\nfun c() = 1\n"
        sha = self.branch({CODE: wording, ARCHITECTURE: "// b\nclass ArchitectureTest\n"})
        self.assertEqual(self.judge(sha), Judgement(["review-guard 파일 1개"], rewords_only=True))
        self.assertEqual(self.judge(sha, body="[skip ci]"), Judgement(["제목이나 본문에 CI를 건너뛰는 표시가 있음", "review-guard 파일 1개"], rewords_only=True))
        self.assertEqual(self.judge(sha, draft=True), Judgement(["열린 ready PR이 아님"], rewords_only=False))
        self.origin.write(CODE, wording.replace("// b", "// c"))
        self.origin.commit("다른 변경")
        self.assertEqual(self.judge(sha), Judgement(["`main`과 충돌함", "review-guard 파일 1개"], rewords_only=True))

    def test_code_change_is_not_rewording(self):
        sha = self.branch({CODE: "// b\nfun a() = 2\n\nfun b() = 1\n\nfun c() = 1\n"})
        self.assertFalse(self.judge(sha).rewords_only)

    def test_check_and_review_reasons_are_listed(self):
        sha = self.branch({CODE: "// b\nfun a() = 1\n\nfun b() = 1\n\nfun c() = 1\n"})
        code, lines, _ = self.run_main(sha, runs=PASSED_RUNS[1:], comments=[stage1_comment(sha)])
        self.assertEqual((code, lines), (0, ["decision=user", "통과하지 않은 검사: harness", "검토 봇이 지금 head의 판정을 내지 않음"]))

    def test_pull_request_whose_base_was_changed_is_left_to_user(self):
        sha = self.branch({CODE: "// b\nfun a() = 1\n\nfun b() = 1\n\nfun c() = 1\n"})
        for event in merge_policy.BASE_CHANGES:
            with self.subTest(event):
                self.assertEqual(self.run_main(sha, events=["committed", event]), (0, ["decision=user", "base를 바꾼 PR임"], ""))

    def test_failure_is_not_a_decision(self):
        sha = "f" * 40
        code, lines, err = self.run_main(sha)
        self.assertEqual((code, lines), (2, [""]))
        self.assertTrue(err.startswith("판정하지 못함: "), err)

    def test_judging_does_not_move_branches(self):
        sha = self.branch({CODE: "// b\nfun a() = 1\n\nfun b() = 1\n\nfun c() = 1\n"})
        before = git("for-each-ref", cwd=self.clone)
        self.run_main(sha)
        self.assertEqual(git("for-each-ref", cwd=self.clone), before)
        self.assertEqual(git("status", "--porcelain", cwd=self.clone), "")


if __name__ == "__main__":
    unittest.main()
