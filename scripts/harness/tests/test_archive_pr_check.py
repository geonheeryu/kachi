from __future__ import annotations

import contextlib
import io
import json
import os
import tempfile
import unittest
from pathlib import Path

import helpers  # 스크립트 디렉터리를 import 경로에 넣는다

import archive_pr_check as check

# 이 검사기의 api()는 404를 가리려고 gh를 직접 부른다. 가짜를 끼우지 않은 호출은 테스트에서 실패한다
check.api = helpers.refuse_gh

NAME = "011-옛-결정.md"
PATH = f"docs/decisions/{NAME}"
SHA = "61f73478ff6a35d3cccfbe291b0770d4ec41f6e0"
HEAD = "21be4be7adacd1f6415016fc1c3b3d42ec43068f"
MERGE_BASE = "88fb19212138833e6632ee5f2c8caee915a90a5d"
SOURCE = "# 011. 옛 결정\n\n## 결정\n\n결정이다.\n"
NOTE = "> 보관 기록. 2026-12-19 kachi 61f7347에서 이관(PR #65). 지금 유효한지는 kachi의 ADR 목록에서 확인한다."
ARCHIVED = f"# 011. 옛 결정\n\n{NOTE}\n\n## 결정\n\n결정이다.\n"


def archive_pr(**changes) -> dict:
    repo = {"full_name": "o/archive", "owner": {"login": "o"}, "default_branch": "main"}
    pr = {
        "number": 1,
        "state": "open",
        "draft": False,
        "user": {"login": "o"},
        "author_association": "OWNER",
        "base": {"ref": "main", "repo": repo},
        "head": {"sha": HEAD, "repo": {"full_name": "o/archive"}},
    }
    pr.update(changes)
    return pr


def kachi_pull(**changes) -> dict:
    pull = {"state": "open", "merged_at": None, "user": {"login": "o"}, "author_association": "OWNER", "base": {"ref": "main"}, "head": {"sha": "c" * 40, "repo": {"full_name": "o/kachi"}}}
    pull.update(changes)
    return pull


class FakeKachi:
    repo = "o/kachi"

    def __init__(self):
        self.pulls = {65: kachi_pull()}
        self.files = {65: [{"filename": PATH, "status": "removed"}]}
        self.commits = {65: [SHA]}
        self.main_commits: set[str] = set()
        self.contents = {(SHA, PATH): SOURCE, ("main", PATH): SOURCE, (MERGE_BASE, PATH): SOURCE}
        self.issues: list[dict] = []

    def pull(self, number):
        return self.pulls.get(number)

    def pull_files(self, number):
        return self.files.get(number, [])

    def pull_commits(self, number):
        return self.commits.get(number, [])

    def resolve(self, ref):
        return SHA if SHA.startswith(ref) else None

    def on_main(self, sha):
        return sha in self.main_commits

    def deleted_ref(self, pull):
        return MERGE_BASE if pull.get("base", {}).get("ref") == "main" else None

    def file_at(self, ref, path):
        return self.contents.get((ref, path))

    def open_issues(self, number):
        return self.issues


def run(pr: dict | None = None, files: list[dict] | None = None, text: str = ARCHIVED, kachi: FakeKachi | None = None, archived: list[str] | None = None, sender: str | None = "o"):
    archive = check.Archive(pr or archive_pr(), [{"filename": NAME, "status": "added"}] if files is None else files, lambda path: text, archived or ["README.md"], lambda: archived or ["README.md"])
    return check.evaluate(archive, kachi or FakeKachi(), sender)


class EligibilityTests(unittest.TestCase):
    def test_owner_pr_adding_one_adr_passes(self):
        self.assertEqual(run(), (check.PASS, []))

    def test_fork_pr_is_not_eligible(self):
        outcome, reasons = run(archive_pr(head={"sha": HEAD, "repo": {"full_name": "stranger/archive"}}))
        self.assertEqual(outcome, check.SKIP)
        self.assertIn("보관 저장소의 브랜치에서 연 PR이 아니다", reasons)

    def test_deleted_fork_is_not_eligible(self):
        outcome, _ = run(archive_pr(head={"sha": HEAD, "repo": None}))
        self.assertEqual(outcome, check.SKIP)

    def test_pr_by_other_account_is_not_eligible(self):
        outcome, reasons = run(archive_pr(user={"login": "stranger"}, author_association="COLLABORATOR"))
        self.assertEqual((outcome, reasons), (check.SKIP, ["저장소 소유자가 연 PR이 아니다"]))

    def test_push_by_other_account_is_not_eligible(self):
        outcome, reasons = run(sender="stranger")
        self.assertEqual((outcome, reasons), (check.SKIP, ["이벤트를 일으킨 계정이 저장소 소유자가 아니다"]))

    def test_draft_and_other_base_are_not_eligible(self):
        outcome, reasons = run(archive_pr(draft=True, base={"ref": "dev", "repo": archive_pr()["base"]["repo"]}))
        self.assertEqual(outcome, check.SKIP)
        self.assertEqual(reasons, ["draft PR이다", "base가 기본 브랜치 `main`가 아니다"])

    def test_change_other_than_adding_root_adr_is_left_to_owner(self):
        files = [{"filename": NAME, "status": "added"}, {"filename": "README.md", "status": "modified"}, {"filename": "docs/012-x.md", "status": "added"}, {"filename": "010-y.md", "status": "removed"}]
        outcome, reasons = run(files=files)
        self.assertEqual(outcome, check.SKIP)
        self.assertEqual(len(reasons), 3)

    def test_no_files_is_not_eligible(self):
        self.assertEqual(run(files=[]), (check.SKIP, ["바뀐 파일이 없다"]))


class FileTests(unittest.TestCase):
    def errors(self, **kwargs) -> list[str]:
        outcome, errors = run(**kwargs)
        self.assertEqual(outcome, check.FAIL if errors else check.PASS)
        return errors

    def test_missing_note_fails(self):
        errors = self.errors(text=SOURCE)
        self.assertIn("보관 안내 줄", errors[0])

    def test_note_with_other_wording_fails(self):
        errors = self.errors(text=ARCHIVED.replace("kachi의 ADR 목록", "kachi README의 ADR 목록"))
        self.assertEqual(len(errors), 1)

    def test_invalid_date_fails(self):
        errors = self.errors(text=ARCHIVED.replace("2026-12-19", "2026-13-40"))
        self.assertEqual(errors, [f"{NAME}: 안내 줄의 날짜 `2026-13-40`가 날짜가 아니다"])

    def test_body_change_besides_note_fails(self):
        errors = self.errors(text=ARCHIVED.replace("결정이다.", "고친 결정이다."))
        self.assertEqual(len(errors), 1)
        self.assertIn("5번째 줄부터 다르다", errors[0])

    def test_commit_outside_kachi_main_and_pr_fails(self):
        kachi = FakeKachi()
        kachi.commits[65] = []
        errors = self.errors(kachi=kachi)
        self.assertEqual(errors, [f"{NAME}: 커밋 `61f7347`이 kachi main에도 PR #65에도 없다"])

    def test_commit_on_kachi_main_passes_without_pr_commit(self):
        kachi = FakeKachi()
        kachi.commits[65] = []
        kachi.main_commits.add(SHA)
        self.assertEqual(self.errors(kachi=kachi), [])

    def test_unknown_commit_fails(self):
        errors = self.errors(text=ARCHIVED.replace("61f7347", "abcdef0"))
        self.assertEqual(errors, [f"{NAME}: 안내 줄의 커밋 `abcdef0`을 kachi에서 하나로 찾지 못했다"])

    def test_kachi_pr_must_exist(self):
        kachi = FakeKachi()
        del kachi.pulls[65]
        errors = self.errors(kachi=kachi)
        self.assertIn(f"{NAME}: 안내 줄의 kachi PR #65이 없다", errors)

    def test_kachi_pr_from_fork_or_other_author_fails(self):
        kachi = FakeKachi()
        kachi.pulls[65] = kachi_pull(head={"repo": {"full_name": "stranger/kachi"}}, user={"login": "stranger"}, author_association="CONTRIBUTOR")
        errors = self.errors(kachi=kachi)
        self.assertIn(f"{NAME}: kachi PR #65이 kachi 저장소의 브랜치에서 연 PR이 아니다", errors)
        self.assertIn(f"{NAME}: kachi PR #65을 kachi 소유자가 열지 않았다", errors)

    def test_kachi_pr_closed_without_merge_fails_and_merged_passes(self):
        kachi = FakeKachi()
        kachi.pulls[65] = kachi_pull(state="closed")
        self.assertEqual(self.errors(kachi=kachi), [f"{NAME}: kachi PR #65이 병합되지 않고 닫혔다"])
        kachi.pulls[65] = kachi_pull(state="closed", merged_at="2026-12-19T00:00:00Z")
        del kachi.contents[("main", PATH)]
        self.assertEqual(self.errors(kachi=kachi), [])

    def test_kachi_pr_must_remove_the_adr(self):
        kachi = FakeKachi()
        kachi.files[65] = [{"filename": "README.md", "status": "modified"}]
        self.assertEqual(self.errors(kachi=kachi), [f"{NAME}: kachi PR #65이 `{PATH}`를 지우지 않는다"])

    def test_unimplemented_mark_fails(self):
        marked = SOURCE.replace("결정이다.", "> 미구현. 이슈 #9. 지금 동작은 docs/README.md")
        kachi = FakeKachi()
        kachi.contents = {(SHA, PATH): marked, ("main", PATH): marked, (MERGE_BASE, PATH): marked}
        errors = self.errors(text=ARCHIVED.replace("결정이다.", "> 미구현. 이슈 #9. 지금 동작은 docs/README.md"), kachi=kachi)
        self.assertEqual(errors, [f"{NAME}: 이관 조건 1. kachi `61f7347`의 `{PATH}`:5에 `> 미구현` 표시가 있다"])

    def test_old_version_that_the_kachi_pr_does_not_delete_fails(self):
        kachi = FakeKachi()
        kachi.pulls[65] = kachi_pull(state="closed", merged_at="2026-12-19T00:00:00Z")
        del kachi.contents[("main", PATH)]
        kachi.contents[(MERGE_BASE, PATH)] = SOURCE.replace("결정이다.", "> 미구현. 이슈 #9. 지금 동작은 docs/README.md")
        self.assertEqual(self.errors(kachi=kachi), [f"{NAME}: 안내 줄의 커밋의 `{PATH}`가 kachi PR #65이 지우는 판(`88fb192`)과 다르다. 지우는 판에서 다시 이관한다"])

    def test_unknown_deleted_version_fails(self):
        kachi = FakeKachi()
        kachi.pulls[65] = kachi_pull(base={"ref": "gone"})
        self.assertEqual(self.errors(kachi=kachi), [f"{NAME}: kachi PR #65이 지우는 `{PATH}`의 판을 찾지 못했다"])

    def test_open_adr_issue_fails(self):
        kachi = FakeKachi()
        kachi.issues = [{"number": 57, "title": "남은 구현"}]
        self.assertEqual(self.errors(kachi=kachi), [f"{NAME}: 이관 조건 2. kachi에 열린 이슈 #57(adr:011)가 있다"])

    def test_kachi_main_changed_after_the_commit_fails(self):
        kachi = FakeKachi()
        kachi.contents[("main", PATH)] = SOURCE + "고친 줄\n"
        errors = self.errors(kachi=kachi)
        self.assertEqual(len(errors), 1)
        self.assertIn("kachi main", errors[0])

    def test_same_number_already_archived_fails(self):
        errors = self.errors(archived=["README.md", "011-다른-결정.md"])
        self.assertEqual(errors, [f"{NAME}: 보관 저장소에 같은 번호의 파일 `011-다른-결정.md`이 있다"])

    def test_unreadable_head_file_fails(self):
        archive = check.Archive(archive_pr(), [{"filename": NAME, "status": "added"}], lambda path: None, [], lambda: [])
        self.assertEqual(check.evaluate(archive, FakeKachi(), "o"), (check.FAIL, [f"{NAME}: head에서 파일을 읽지 못했다"]))

    def test_crlf_note_line_fails(self):
        errors = self.errors(text=ARCHIVED.replace(NOTE + "\n", NOTE + "\r\n"))
        self.assertIn("보관 안내 줄", errors[0])


class ApplyTests(unittest.TestCase):
    def setUp(self):
        self.calls: list[tuple] = []
        self.saved = (check.github_api.gh, check.github_api.issue_comments, check.fetch_archive, check.GitHubKachi, os.environ.get("GITHUB_OUTPUT"))
        check.github_api.issue_comments = lambda repo, number: [
            {"id": 3, "user": {"login": "stranger"}, "body": check.MARKER},
            {"id": 4, "user": {"login": "github-actions[bot]"}, "body": check.MARKER + "\n옛 결과"},
        ]
        check.fetch_archive = lambda repo, number: check.Archive(archive_pr(), [{"filename": NAME, "status": "added"}], lambda path: ARCHIVED, [], lambda: [])
        check.GitHubKachi = lambda repo: FakeKachi()
        self.dir = tempfile.TemporaryDirectory()
        self.output = Path(self.dir.name) / "output"
        os.environ["GITHUB_OUTPUT"] = str(self.output)

    def tearDown(self):
        check.github_api.gh, check.github_api.issue_comments, check.fetch_archive, check.GitHubKachi, saved_output = self.saved
        if saved_output is None:
            os.environ.pop("GITHUB_OUTPUT", None)
        else:
            os.environ["GITHUB_OUTPUT"] = saved_output
        self.dir.cleanup()

    def main(self, *args: str) -> int:
        with contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO()):
            return check.main(["--pr", "1", "--repo", "o/archive", "--kachi", "o/kachi", *args])

    def outputs(self) -> dict[str, str]:
        if not self.output.exists():
            return {}
        return dict(line.split("=", 1) for line in self.output.read_text().splitlines())

    def fake_gh(self, fail_on: str = "never"):
        def gh(path, *args, stdin=None, check=True):
            self.calls.append((path, *args, stdin))
            if fail_on in path:
                raise RuntimeError("HTTP 502")
            return ""
        return gh

    def test_pass_updates_own_comment_and_hands_checked_head_to_workflow(self):
        check.github_api.gh = self.fake_gh()
        self.assertEqual(self.main("--sender", "o", "--apply"), 0)
        self.assertEqual([call[:3] for call in self.calls], [("repos/o/archive/issues/comments/4", "-X", "PATCH")])
        self.assertIn("스쿼시 병합한다", json.loads(self.calls[0][-1])["body"])
        self.assertEqual(self.outputs(), {"outcome": "pass", "head": HEAD})

    def test_same_number_merged_during_check_is_not_handed_off(self):
        check.github_api.gh = self.fake_gh()
        check.fetch_archive = lambda repo, number: check.Archive(archive_pr(), [{"filename": NAME, "status": "added"}], lambda path: ARCHIVED, [], lambda: ["011-다른-결정.md"])
        self.assertEqual(self.main("--sender", "o", "--apply"), 1)
        self.assertEqual(self.outputs()["outcome"], "fail")
        self.assertIn("같은 번호의 파일 `011-다른-결정.md`", json.loads(self.calls[0][-1])["body"])

    def test_skip_writes_comment_and_succeeds(self):
        check.github_api.gh = self.fake_gh()
        self.assertEqual(self.main("--sender", "stranger", "--apply"), 0)
        self.assertEqual([call[0] for call in self.calls], ["repos/o/archive/issues/comments/4"])
        self.assertEqual(self.outputs()["outcome"], "skip")

    def test_violation_writes_comment_and_fails(self):
        check.github_api.gh = self.fake_gh()
        check.fetch_archive = lambda repo, number: check.Archive(archive_pr(), [{"filename": NAME, "status": "added"}], lambda path: SOURCE, [], lambda: [])
        self.assertEqual(self.main("--sender", "o", "--apply"), 1)
        self.assertEqual(self.outputs()["outcome"], "fail")

    def test_comment_failure_does_not_hand_off_to_merge(self):
        check.github_api.gh = self.fake_gh(fail_on="/comments")
        self.assertEqual(self.main("--sender", "o", "--apply"), 1)
        self.assertEqual(self.outputs(), {"outcome": "error"})

    def test_malformed_head_is_not_handed_off(self):
        check.github_api.gh = self.fake_gh()
        check.fetch_archive = lambda repo, number: check.Archive(archive_pr(head={"sha": "main\nhead=x", "repo": {"full_name": "o/archive"}}), [{"filename": NAME, "status": "added"}], lambda path: ARCHIVED, [], lambda: [])
        self.assertEqual(self.main("--sender", "o", "--apply"), 2)
        self.assertEqual(self.outputs(), {"outcome": "error"})

    def test_unexpected_api_shape_rewrites_comment_and_exits_2(self):
        check.github_api.gh = self.fake_gh()

        class Broken(FakeKachi):
            def pull(self, number):
                raise AttributeError("'list' object has no attribute 'get'")

        check.GitHubKachi = lambda repo: Broken()
        self.assertEqual(self.main("--sender", "o", "--apply"), 2)
        self.assertIn("확인하지 못했다", json.loads(self.calls[-1][-1])["body"])
        self.assertEqual(self.outputs(), {"outcome": "error"})

    def test_without_apply_writes_nothing(self):
        check.github_api.gh = self.fake_gh()
        self.assertEqual(self.main("--sender", "stranger"), 3)
        self.assertEqual(self.calls, [])
        self.assertEqual(self.outputs(), {})

    def test_fetch_failure_rewrites_comment_and_exits_2(self):
        check.github_api.gh = self.fake_gh()

        def broken(repo, number):
            raise RuntimeError("HTTP 502")

        check.fetch_archive = broken
        self.assertEqual(self.main("--sender", "o", "--apply"), 2)
        self.assertIn("확인하지 못했다", json.loads(self.calls[-1][-1])["body"])
        self.assertEqual(self.outputs(), {"outcome": "error"})


class NoteTests(unittest.TestCase):
    def test_split_note_returns_body_without_note_and_blank_line(self):
        matched, body = check.split_note(ARCHIVED)
        self.assertEqual(matched.groups(), ("2026-12-19", "61f7347", "65"))
        self.assertEqual(body, SOURCE)

    def test_note_must_follow_title_and_blank_line(self):
        self.assertEqual(check.split_note(f"{NOTE}\n\n# 011\n"), (None, ""))
        self.assertEqual(check.split_note(f"# 011\n{NOTE}\n\n본문\n"), (None, ""))


if __name__ == "__main__":
    unittest.main()
