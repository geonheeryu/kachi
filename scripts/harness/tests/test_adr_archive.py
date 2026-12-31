from __future__ import annotations

import json
import unittest
from unittest import mock

import adr_archive
import archive_pr_check
import github_api
import merge_policy
import merge_pulls
import merge_report
import pr_risk
from helpers import SCRIPTS_DIR, Repo, git, head
from review_fakes import AUTHOR, stage1_comment
from test_merge_policy import PASSED_RUNS, pull, summary

ROOT = SCRIPTS_DIR.parents[1]
REPO = f"{AUTHOR}/kachi"
ADR = "docs/decisions/070-관리자-로그인.md"
OTHER_ADR = "docs/decisions/071-수집.md"
DOC = "docs/도메인모델-user.md"
TEXT = "# 070. 관리자 로그인\n\n## 결정\n\n비밀번호를 해시로 저장한다.\n"
INDEX_TEXT = (
    "# ADR 목록\n\n| ADR | 요약 |\n| --- | --- |\n"
    "| [070. 관리자 로그인](070-관리자-로그인.md) | 로그인 |\n| [071. 수집](071-수집.md) | 수집 |\n"
)
ARCHIVED_INDEX = INDEX_TEXT.replace("](070-", f"]({adr_archive.ARCHIVE_URL}070-")
BODY = f"## 이관 조건\n\n| ADR | 결정 | 지금 적은 자리 |\n| --- | --- | --- |\n| 070의 \"결과\" | 비밀번호를 해시로 저장 | `{DOC}` \"비밀번호\" |\n"
NUMBERS = {"070"}
ITEM = "- 보관 저장소 <code>geonheeryu/kachi-adr-archive</code>에 세 ADR 파일이 실제로 있는지는 확인하지 못했다."
LINK_ITEM = "- 보관 저장소 <code>geonheeryu/kachi-adr-archive</code>에 ADR 070 파일이 병합되어 새 링크가 열리는지는 확인하지 못했다."


def archived(text=TEXT, pr=7):
    title, rest = text.split("\n\n", 1)
    return f"{title}\n\n> 보관 기록. 2026-12-30 kachi 3924d76f9에서 이관(PR #{pr}). 지금 유효한지는 kachi의 ADR 목록에서 확인한다.\n\n{rest}"


def unconfirmed(*items):
    return "\n#### 봇이 확인하지 못한 것\n" + "\n".join(items) + "\n\n<details>\n</details>\n"


class ArchiveTests(unittest.TestCase):
    """ADR과 현행 문서가 있는 임시 저장소."""

    def setUp(self):
        self.repo = Repo()
        self.addCleanup(self.repo.cleanup)
        for path, text in {ADR: TEXT, OTHER_ADR: "# 071. 수집\n", adr_archive.INDEX: INDEX_TEXT, DOC: "# 사용자\n"}.items():
            self.repo.write(path, text)
        self.base = self.repo.commit("ADR")

    def archive(self, files=None, removed=(ADR,), index=ARCHIVED_INDEX):
        git("switch", "-q", "-C", "pr", self.base, cwd=self.repo.root)
        for path in removed:
            self.repo.root.joinpath(path).unlink()
        for path, text in {adr_archive.INDEX: index, DOC: "# 사용자\n\n비밀번호는 해시로 저장한다.\n", **(files or {})}.items():
            self.repo.write(path, text)
        return self.repo.commit("이관")

    def commit_reasons(self, sha):
        return adr_archive.commit_reasons(self.repo.root, adr_archive.find(self.repo.root, self.base, sha), (DOC,))


class CommitReasonTests(ArchiveTests):
    BLOCKED = ["이관할 때 바꿀 수 없는 파일 1개"]
    INDEX_CHANGED = ["ADR 목록에서 지운 ADR의 링크를 보관 저장소의 주소로 바꾼 것 말고도 바뀐 것이 있음"]

    def test_archiving_only_has_no_reason(self):
        self.assertEqual(self.commit_reasons(self.archive()), [])

    def test_change_without_removed_adr_is_not_archiving(self):
        sha = self.archive(removed=(), index=INDEX_TEXT)
        self.assertIsNone(adr_archive.find(self.repo.root, self.base, sha))

    def test_file_outside_archiving_is_a_reason(self):
        for name, files in {
            "코드": {"app/A.kt": "fun a() = 1\n"},
            "허용하지 않은 문서": {"docs/guide.md": "바꾼 안내\n"},
            "남은 ADR의 본문": {OTHER_ADR: "# 071. 수집\n\n바꾼 결정\n"},
            "새 ADR": {"docs/decisions/072-새-결정.md": "# 072. 새 결정\n"},
            # git이 이름 변경으로 짝짓는 파일
            "옮겨 적은 ADR": {"docs/070-관리자-로그인.md": TEXT},
        }.items():
            with self.subTest(name):
                self.assertEqual(self.commit_reasons(self.archive(files)), self.BLOCKED)

    def test_new_or_executable_document_is_a_reason(self):
        sha = self.archive()
        git("update-index", "--chmod=+x", DOC, cwd=self.repo.root)
        git("commit", "-q", "-m", "권한", cwd=self.repo.root)
        self.assertEqual(self.commit_reasons(head(self.repo)), self.BLOCKED)
        archiving = adr_archive.find(self.repo.root, self.base, sha)
        self.assertEqual(adr_archive.commit_reasons(self.repo.root, archiving, ()), self.BLOCKED)

    def test_index_may_change_only_links_of_removed_adr(self):
        for name, index in {
            "링크를 바꾸지 않은 목록과 다른 요약": ARCHIVED_INDEX.replace("| 로그인 |", "| 바꾼 요약 |"),
            "남은 ADR의 링크": ARCHIVED_INDEX.replace("](071-", f"]({adr_archive.ARCHIVE_URL}071-"),
            "다른 저장소의 주소": ARCHIVED_INDEX.replace("geonheeryu/kachi-adr-archive", "someone/kachi-adr-archive"),
            "끝의 줄바꿈": ARCHIVED_INDEX.rstrip("\n"),
        }.items():
            with self.subTest(name):
                self.assertEqual(self.commit_reasons(self.archive(index=index)), self.INDEX_CHANGED)

    def test_unfinished_adr_is_a_reason(self):
        self.repo.write(ADR, f"{TEXT}\n> 미구현: 요청 수 제한\n")
        self.base = self.repo.commit("미구현 표시")
        self.assertEqual(self.commit_reasons(self.archive()), ["ADR 070에 `> 미구현` 표시가 있음"])

    def test_remaining_path_reference_is_a_reason(self):
        for name, files, expected in [
            ("파일 경로", {DOC: f"`{ADR}` 참고\n"}, ["ADR 070을 파일 경로로 가리키는 곳이 있음"]),
            ("보관 저장소의 주소", {DOC: f"{adr_archive.ARCHIVE_URL}070-관리자-로그인.md\n"}, []),
        ]:
            with self.subTest(name):
                self.assertEqual(self.commit_reasons(self.archive(files)), expected)

    def test_removed_index_is_a_reason(self):
        sha = self.archive(removed=(ADR, OTHER_ADR))
        self.repo.root.joinpath(adr_archive.INDEX).unlink()
        self.assertNotEqual(sha, self.repo.commit("목록 삭제"))
        self.assertEqual(self.commit_reasons(head(self.repo)), self.BLOCKED + self.INDEX_CHANGED)


class PullReasonTests(ArchiveTests):
    """보관 저장소, 열린 이슈, 본문의 표를 보는 조건."""

    def setUp(self):
        super().setUp()
        self.archiving = adr_archive.find(self.repo.root, self.base, self.archive())
        self.copy, self.issues = archived(), []

    def read_copy(self, path, *args, raw=False):
        self.assertTrue(raw and path.startswith("repos/geonheeryu/kachi-adr-archive/contents/070-") and path.endswith("?ref=main"))
        if self.copy is None:
            raise archive_pr_check.NotFound(path)
        return self.copy

    def reasons(self, body=BODY):
        with (
            mock.patch.object(archive_pr_check, "api", self.read_copy),
            mock.patch.object(github_api, "gh", lambda *_, **__: "\n".join(map(json.dumps, self.issues))),
        ):
            return adr_archive.pull_reasons(self.repo.root, REPO, pull(body=body), self.archiving, (DOC,))

    def test_archived_copy_and_table_have_no_reason(self):
        self.assertEqual(self.reasons(), [])
        self.assertEqual(self.reasons(BODY.replace("\n", "\r\n")), [])

    def test_copy_must_be_the_removed_file_moved_by_this_pull_request(self):
        for name, copy, expected in [
            ("파일이 없음", None, "보관 저장소에 ADR 070의 파일이 없음"),
            ("내용이 다름", archived(TEXT.replace("해시", "원문")), "보관 저장소의 ADR 070이 지운 파일과 다름"),
            ("안내 줄이 없음", TEXT, "보관 저장소의 ADR 070이 지운 파일과 다름"),
            ("다른 PR", archived(pr=8), "보관 저장소의 ADR 070이 다른 PR에서 옮긴 것임"),
        ]:
            with self.subTest(name):
                self.copy = copy
                self.assertEqual(self.reasons(), [expected])

    def test_open_issue_is_a_reason_but_pull_request_is_not(self):
        self.issues = [{"number": 9, "title": "남은 일", "pull_request": None}, {"number": 10, "title": "PR", "pull_request": {"url": "u"}}]
        self.assertEqual(self.reasons(), ["ADR 070의 열린 이슈 #9이 있음"])

    def test_table_must_list_adr_and_changed_documents(self):
        no_adr, no_doc = "본문의 이관 표에 ADR 070이 없음", f"본문의 이관 표에 바뀐 문서 `{DOC}`가 없음"
        for name, body, expected in [
            ("본문이 없음", None, [no_adr, no_doc]),
            ("표가 없음", f"ADR 070은 `{DOC}`에 적음", [no_adr, no_doc]),
            ("다른 표", BODY.replace("| ADR | 결정 | 지금 적은 자리 |", "| 번호 | 결정 | 자리 |"), [no_adr, no_doc]),
            ("번호가 더 긴 수의 일부", BODY.replace("| 070의", "| 1070의"), [no_adr]),
            ("문서가 결정 칸에만 있음", BODY.replace(f"`{DOC}`", "ADR 074").replace("해시로 저장", f"`{DOC}`"), [no_doc]),
            ("자리가 빈 행", BODY.replace(f"`{DOC}` \"비밀번호\"", ""), [no_adr, no_doc]),
        ]:
            with self.subTest(name):
                self.assertEqual(self.reasons(body), expected)


class BotSummaryTests(unittest.TestCase):
    def test_section_about_archived_copy_only_is_removed(self):
        for items in ([ITEM, ITEM], [LINK_ITEM], ["- 보관 저장소에 ADR 070 파일이 병합됐는지는 확인하지 못했다."]):
            with self.subTest(items):
                self.assertNotIn(merge_policy.SUMMARY_SECTION, adr_archive.without_archive_items(unconfirmed(*items), NUMBERS))

    def test_section_with_anything_else_is_left(self):
        for name, items in {
            "이관과 무관한 항목": [LINK_ITEM, "- <code>TeiHttpClient.kt&#58;53</code>의 <code>invalidResponse</code>가 재시도 대상(transient)으로 분류되는지는 읽지 않았다."],
            "뒤에 붙은 말": [f"{ITEM} 옮긴 문장도 읽지 못했다."],
            "항목 안의 다른 말": [ITEM.replace("있는지는", "있는지와 옮긴 문장이 맞는지는")],
            "지우지 않은 ADR": [LINK_ITEM.replace("070", "071")],
            "다른 저장소": [ITEM.replace("geonheeryu/", "someone/")],
            "생략한 항목": [ITEM, "- 리뷰어마다 5개를 넘어 2개는 적지 않았다."],
        }.items():
            with self.subTest(name):
                self.assertEqual(adr_archive.without_archive_items(unconfirmed(*items), NUMBERS), unconfirmed(*items))

    def test_other_section_is_left(self):
        text = "\n#### 질문\n- 이름이 맞는가\n" + unconfirmed(ITEM)
        self.assertIn("#### 질문", adr_archive.without_archive_items(text, NUMBERS))


class JudgeTests(ArchiveTests):
    """이관 PR 하나를 처음부터 끝까지 판정하고, 병합한 커밋을 비교한다."""

    def setUp(self):
        super().setUp()
        git("config", "uploadpack.allowAnySHA1InWant", "true", cwd=self.repo.root)
        git("remote", "add", "origin", str(self.repo.root), cwd=self.repo.root)

    def judge(self, sha, base=None, copy=archived(), items=(ITEM,), **changes):
        info = pull(**{"head": {"sha": sha, "repo": {"full_name": REPO}}, "body": BODY, **changes})
        pages = {
            "/check-runs": PASSED_RUNS, "/issues/7/timeline": [], "/pulls/7/comments": [], "/pulls/7/reviews": [],
            "/issues/7/comments": [stage1_comment(sha), summary(sha=sha, text=unconfirmed(*items))],
            "issues?labels=adr:070&state=open&per_page=100": [],
        }

        def gh(path, *_, **__):
            return "\n".join(json.dumps(item) for item in next(items for end, items in pages.items() if path.endswith(end)))

        rules = pr_risk.load_rules(ROOT / ".agents" / "pr-risk-rules.json")["rules"]
        with mock.patch.object(github_api, "gh", gh), mock.patch.object(archive_pr_check, "api", lambda *_, **__: copy):
            return merge_policy.judge(self.repo.root, REPO, info, base or self.base, rules, (DOC,))

    def test_archiving_pull_request_is_judged_as_its_kind(self):
        sha = self.archive()
        self.assertEqual(self.judge(sha), merge_policy.Judgement([], rewords_only=False, kind=merge_policy.ARCHIVE))
        self.assertEqual(self.judge(sha, title="docs: 이관 [skip ci]").reasons, ["제목이나 본문에 CI를 건너뛰는 표시가 있음"])
        self.assertEqual(self.judge(sha, items=[f"{ITEM} 문장도 못 읽었다."]).reasons, ["검토 봇의 요약에 사용자가 볼 것이 있음"])

    def test_every_missing_condition_is_listed(self):
        judgement = self.judge(self.archive({"app/A.kt": "fun a() = 1\n"}), copy=archived(pr=8), body="표 없음")
        self.assertEqual((judgement.kind, len(judgement.reasons)), (merge_policy.ARCHIVE, 4))

    def test_result_is_compared_with_latest_main(self):
        sha = self.archive()
        git("switch", "-q", "main", cwd=self.repo.root)
        self.repo.write("app/A.kt", "fun a() = 1\n")
        latest = self.repo.commit("다른 PR의 병합")
        self.assertEqual(self.judge(sha, base=latest).reasons, [])
        self.repo.write("docs/guide.md", f"`{ADR}` 참고\n")
        latest = self.repo.commit("경로 참조가 생김")
        self.assertEqual(self.judge(sha, base=latest).reasons, ["ADR 070을 파일 경로로 가리키는 곳이 있음"])

    def test_conflict_is_a_reason(self):
        sha = self.archive()
        git("switch", "-q", "main", cwd=self.repo.root)
        self.repo.write(DOC, "# 사용자\n\n다른 문장\n")
        self.assertEqual(self.judge(sha, base=self.repo.commit("같은 자리를 바꿈")).reasons, ["`main`과 충돌함"])

    def test_merged_commit_is_compared_as_archiving(self):
        for name, files, expected in [
            ("이관만", {}, (True, "끝난 ADR을 옮긴 변경만 있음")),
            ("코드도", {"app/A.kt": "fun a() = 1\n"}, (False, "이관의 조건을 벗어남(이관할 때 바꿀 수 없는 파일 1개). 직접 확인해야 함")),
        ]:
            with self.subTest(name):
                sha = self.archive(files)
                with mock.patch.object(github_api, "gh", lambda *_: json.dumps({"parents": [{"sha": self.base}]})):
                    self.assertEqual(merge_pulls.comparison(self.repo.root, REPO, sha, (DOC,)), expected)


class PolicyTests(unittest.TestCase):
    POLICY = ROOT / ".agents" / "merge-policy.json"

    def test_allowed_documents_exist_and_do_not_hold_working_rules(self):
        docs = merge_policy.load_policy(self.POLICY).docs
        rules = pr_risk.load_rules(ROOT / ".agents" / "pr-risk-rules.json")["rules"]
        self.assertTrue(docs)
        for path in docs:
            with self.subTest(path):
                self.assertTrue(ROOT.joinpath(path).is_file())
                self.assertFalse(any(rule["tier"] == "review-guard" for rule in pr_risk.matched_rules({"filename": path, "status": "modified"}, rules)))
        forbidden = {
            "docs/README.md", "docs/개발가이드.md", "docs/패키지구조.md", "docs/아키텍처.md", "docs/테스트전략.md", "docs/SDD.md", "docs/브랜치전략.md",
            "docs/리뷰봇.md", "docs/자동병합.md", "docs/자동병합-설치.md", "docs/user-intervention.md", adr_archive.INDEX,
        }
        self.assertEqual(forbidden & set(docs), set())

    def test_modes_are_separate_and_halted_together(self):
        with mock.patch.object(merge_policy, "load_kinds", return_value={
            merge_policy.KIND: {"mode": "active"}, merge_policy.ARCHIVE: {"mode": "observe", "docs": []},
        }):
            for halt, expected in [("", "active"), ("true", merge_policy.HALTED)]:
                with self.subTest(halt=halt), mock.patch.dict("os.environ", {"LOOP_MERGE_HALT": halt}):
                    self.assertEqual(merge_policy.load_policy(self.POLICY).modes, {merge_policy.KIND: expected, merge_policy.ARCHIVE: "observe"})

    def test_archiving_pull_request_gets_comment_even_if_not_mergeable(self):
        judgement = merge_policy.Judgement(["보관 저장소에 ADR 070의 파일이 없음"], rewords_only=False, kind=merge_policy.ARCHIVE)
        with mock.patch.object(github_api, "issue_comments", return_value=[]), mock.patch.object(merge_report, "put_comment") as put:
            merge_report.report(REPO, pull(), "active", judgement)
        self.assertIn("- 보관 저장소에 ADR 070의 파일이 없음", put.call_args.args[3])
        self.assertIn("끝난 ADR을 보관 저장소로 옮긴 PR이고 조건을 모두 채웠다", merge_report.render("active", "a" * 40, [], merge_policy.ARCHIVE))


if __name__ == "__main__":
    unittest.main()
