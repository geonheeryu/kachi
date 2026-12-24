from __future__ import annotations

import contextlib
import io
import json
import tempfile
import unittest
from pathlib import Path
from urllib.parse import unquote

import helpers  # noqa: F401  스크립트 디렉터리를 import 경로에 넣는다

import issue_check
import spec_check

RULES = issue_check.load_rules(issue_check.DEFAULT_RULES)
REPO, PARENT, PR, SPEC_ID = "o/r", 55, 147, 900
URL = f"https://github.com/{REPO}/issues/{PARENT}#issuecomment-{SPEC_ID}"
SPEC = """<!-- stage-spec -->
### 단계
하네스: 대조 스크립트

### 수정 범위
- `scripts/a.py`
- `docs/*.md`
- `docs/images/`
- `scripts/new.py` (신규)

### 설계
- 값을 정한다

### 완료 조건
```sh
python3 scripts/harness/check_docs.py
```
"""
PARENT_BODY = f"### 단계\n- 문서: 운영 문서 #140\n- 하네스: 대조 스크립트 #{PR}\n- 워크플로: 표시\n"
QUESTION = "### 확인 필요\n- 옛 줄을 지울지\n"


def comment(comment_id: int, body: str, association: str = "OWNER") -> dict:
    return {"id": comment_id, "body": body, "author_association": association}


def verdict(spec: str = SPEC, association: str = "OWNER") -> dict:
    return comment(901, f"<!-- stage-verdict {spec_check.fingerprint(spec)} -->\n## 판정: 승인", association)


def changed(name: str, status: str = "modified", previous: str | None = None) -> dict:
    return {"filename": name, "status": status, "previous_filename": previous}


class FakeGh:
    """github_api.gh 자리에 끼운다. 부른 인자를 calls에 남긴다. fails에 든 글이 경로에 있으면 실패한다."""

    def __init__(self):
        self.calls: list[tuple[str, ...]] = []
        self.fails = ""
        self.body = f"## 개요\n바꿈\nRefs #{PARENT} {URL}\n"
        self.parents = [PARENT]
        self.parent_body = PARENT_BODY
        self.comments = [comment(SPEC_ID, SPEC), verdict()]
        self.files = [changed("scripts/a.py"), changed("docs/SDD.md"), changed("scripts/new.py", "added")]
        self.changed_files: int | None = None
        self.truncated = False
        self.trees = {"base": {"scripts/a.py": "", "docs/SDD.md": "", "docs/images/a.svg": ""}, "head": {}}

    def __call__(self, path: str, *args: str, stdin=None, check=True) -> str:
        self.calls.append((path, *args))
        if self.fails and self.fails in path:
            raise RuntimeError("API 오류")
        if path == f"repos/{REPO}/pulls/{PR}/files":
            return "\n".join(json.dumps(item) for item in self.files)
        if path == f"repos/{REPO}/pulls/{PR}":
            if ".changed_files" in args:
                return str(len(self.files) if self.changed_files is None else self.changed_files)
            return json.dumps({"number": PR, "body": self.body, "base": {"sha": "base"}, "head": {"sha": "head"}})
        if path.endswith("/comments"):
            return "\n".join(json.dumps(item) for item in self.comments)
        if path.startswith(f"repos/{REPO}/issues?labels=kind:parent&state=all"):
            return "\n".join(json.dumps({"number": number, "body": self.parent_body}) for number in self.parents)
        if path.startswith(f"repos/{REPO}/git/trees/"):
            sha = path.rsplit("/", 1)[1].split("?")[0]
            return json.dumps({"truncated": self.truncated, "tree": [{"path": name, "type": "blob"} for name in self.trees[sha]]})
        if path.startswith(f"repos/{REPO}/contents/"):
            name, sha = path.removeprefix(f"repos/{REPO}/contents/").split("?ref=")
            return self.trees[sha][unquote(name)]
        raise AssertionError(f"모르는 호출 {path}")


class SpecCheckCase(unittest.TestCase):
    def setUp(self):
        self.gh = FakeGh()
        saved = spec_check.github_api.gh
        spec_check.github_api.gh = self.gh
        self.addCleanup(setattr, spec_check.github_api, "gh", saved)

    def compare(self) -> tuple[str, list[str]]:
        return spec_check.compare(REPO, PR, RULES)

    def use_spec(self, spec: str) -> None:
        self.gh.comments = [comment(SPEC_ID, spec), verdict(spec)]

    def only_error(self, expected: str) -> None:
        outcome, reasons = self.compare()
        self.assertEqual((outcome, len(reasons)), (spec_check.FAIL, 1), reasons)
        self.assertIn(expected, reasons[0])

    def run_main(self, *argv: str) -> tuple[int, str, str]:
        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            code = spec_check.main(list(argv) or ["--repo", REPO, "--pr", str(PR)])
        return code, out.getvalue(), err.getvalue()


class TargetTests(SpecCheckCase):
    def test_matching_pull_request_passes(self):
        self.assertEqual(self.compare(), (spec_check.PASS, []))

    def test_pull_request_body_with_crlf_passes(self):
        self.gh.body = self.gh.body.replace("\n", "\r\n")
        self.assertEqual(self.compare(), (spec_check.PASS, []))

    def test_pull_request_without_issue_line_is_not_a_target(self):
        self.gh.body = "## 개요\n오타 수정\n"
        self.assertEqual(self.compare(), (spec_check.SKIP, ["본문에 이슈 줄이 없다"]))

    def test_pull_request_of_a_single_issue_is_not_a_target(self):
        self.gh.body = "Closes #7\n"
        self.assertEqual(self.compare(), (spec_check.SKIP, ["부모 이슈의 단계가 아니다"]))

    def test_parent_without_spec_url_fails(self):
        self.gh.body = f"Refs #{PARENT}\n"
        self.only_error("이슈 줄 1개, URL 0개")

    def test_two_spec_urls_fail(self):
        self.gh.body = f"Refs #{PARENT} {URL} {URL}1\n"
        self.only_error("이슈 줄 1개, URL 2개")

    def test_two_issue_lines_fail(self):
        self.gh.body = f"Refs #{PARENT} {URL}\nCloses #7\n"
        self.only_error("이슈 줄 2개, URL 1개")

    def test_other_closing_words_are_not_missed(self):
        for word in ("Fixes", "closes", "- Closes", "Resolved:"):
            with self.subTest(word):
                self.gh.body = f"{word} #{PARENT} {URL}\n"
                self.only_error("줄 첫머리에 `Refs #N`이나 `Closes #N`으로 적는다")

    def test_many_issue_lines_do_not_change_the_target_or_the_number_of_calls(self):
        self.gh.body = "".join(f"- Closes #{number}\n" for number in range(1, 31))
        self.assertEqual(self.compare(), (spec_check.SKIP, ["부모 이슈의 단계가 아니다"]))
        self.assertEqual(len(self.gh.calls), 2)
        self.gh.body += f"Refs #{PARENT}\n"
        self.only_error("이슈 줄 31개, URL 0개")

    def test_spec_url_on_an_issue_that_is_not_a_parent_fails(self):
        self.gh.parents = [56]
        self.only_error("`kind:parent` 레이블이 없다")

    def test_deleted_comment_and_comment_of_another_issue_fail(self):
        self.gh.comments = [verdict()]
        self.only_error("#55의 코멘트가 아니다")
        self.gh.comments = [comment(SPEC_ID, SPEC), verdict()]
        for url in (URL.replace("/55#", "/56#"), URL.replace("o/r", "o/other")):
            with self.subTest(url):
                self.gh.body = f"Refs #{PARENT} {url}\n"
                self.only_error("#55의 코멘트가 아니다")


class SpecContentTests(SpecCheckCase):
    def test_spec_by_an_outsider_is_not_read(self):
        self.gh.comments = [comment(SPEC_ID, SPEC, "NONE"), verdict()]
        self.only_error("쓰기 권한자가 쓴 코멘트가 아니다")

    def test_format_violation_fails(self):
        self.use_spec(SPEC.replace("- 값을 정한다", "TBD"))
        self.only_error("형식: 설계: 필수 항목이 없거나 비었다")

    def test_open_question_fails(self):
        self.use_spec(SPEC + "\n" + QUESTION)
        self.only_error("형식: 확인 필요: 사용자의 답을 받기 전에는")

    def test_paths_are_checked_against_the_base_commit(self):
        del self.gh.trees["base"]["scripts/a.py"]
        self.only_error("형식: 수정 범위: `scripts/a.py`에 맞는 추적 파일이 없다")

    def test_adr_in_scope_is_checked_against_the_base_ledger(self):
        self.use_spec(SPEC.replace("- `scripts/a.py`\n", "- `scripts/a.py`\n- ADR 043\n"))
        self.gh.trees["base"][issue_check.LEDGER] = "| [043. 제목](043-a.md) | 요약 |\n"
        self.assertEqual(self.compare(), (spec_check.PASS, []))
        self.gh.trees["base"][issue_check.LEDGER] = ""
        self.only_error("ADR 043의 행이")

    def test_stage_that_the_parent_does_not_list_fails(self):
        self.gh.parent_body = PARENT_BODY.replace("대조 스크립트", "대조")
        self.only_error("같은 줄이 0개다")

    def test_stage_line_of_another_pull_request_fails(self):
        self.gh.parent_body = PARENT_BODY.replace(f"#{PR}", "#150")
        self.only_error("#150이 적혀 있다")

    def test_stage_line_without_a_number_passes(self):
        self.gh.parent_body = PARENT_BODY.replace(f" #{PR}", "")
        self.assertEqual(self.compare(), (spec_check.PASS, []))


class ScopeTests(SpecCheckCase):
    def test_file_directory_and_glob_cover_changed_paths(self):
        self.gh.files = [changed("docs/images/deep/b.svg", "added"), changed("docs/README.md")]
        self.assertEqual(self.compare(), (spec_check.PASS, []))

    def test_path_outside_the_scope_fails(self):
        self.gh.files.append(changed("scripts/b.py"))
        self.only_error("`scripts/b.py`이 스펙의 범위 밖이다")

    def test_single_star_does_not_cross_directories(self):
        self.gh.files.append(changed("docs/decisions/a.md"))
        self.only_error("`docs/decisions/a.md`이 스펙의 범위 밖이다")

    def test_adr_line_covers_the_file_of_that_number(self):
        spec = SPEC.replace("- `scripts/a.py`\n", "- `scripts/a.py`\n- ADR 043\n")
        self.use_spec(spec)
        self.gh.trees["base"][issue_check.LEDGER] = "| [043. 제목](043-a.md) | 요약 |\n"
        self.gh.files.append(changed("docs/decisions/043-a.md"))
        self.assertEqual(self.compare(), (spec_check.PASS, []))
        self.gh.files.append(changed("docs/decisions/044-b.md"))
        self.only_error("`docs/decisions/044-b.md`이 스펙의 범위 밖이다")

    def test_old_path_of_a_renamed_file_is_checked(self):
        self.gh.files.append(changed("docs/b.md", "renamed", "scripts/b.md"))
        self.only_error("`scripts/b.md`이 스펙의 범위 밖이다")


class VerdictTests(SpecCheckCase):
    def test_spec_changed_after_the_verdict_fails(self):
        self.gh.comments = [comment(SPEC_ID, SPEC.replace("값을 정한다", "값을 바꾼다")), verdict()]
        self.only_error("판정 코멘트가 부모에 없다")

    def test_outsider_with_the_right_fingerprint_does_not_count(self):
        self.gh.comments = [comment(SPEC_ID, SPEC), verdict(association="NONE")]
        self.only_error("판정 코멘트가 부모에 없다")

    def test_fingerprint_must_be_on_the_first_line(self):
        body = verdict()["body"]
        self.gh.comments = [comment(SPEC_ID, SPEC), comment(901, "인용\n" + body)]
        self.only_error("판정 코멘트가 부모에 없다")


class ClosingTests(SpecCheckCase):
    MARK = "# ADR\n\n> 미구현. 이슈 #{0}. 지금 동작은 docs/SDD.md\n"

    def setUp(self):
        super().setUp()
        self.gh.trees["head"] = {"docs/decisions/047-루프.md": self.MARK.format(PARENT), "docs/decisions/README.md": self.MARK.format(PARENT)}

    def test_closing_pull_request_with_a_remaining_mark_fails(self):
        self.gh.body = self.gh.body.replace("Refs", "Closes")
        self.only_error("docs/decisions/047-루프.md:3에")

    def test_mark_of_another_issue_passes(self):
        self.gh.body = self.gh.body.replace("Refs", "Closes")
        self.gh.trees["head"]["docs/decisions/047-루프.md"] = self.MARK.format("550")
        self.assertEqual(self.compare(), (spec_check.PASS, []))

    def test_mark_is_not_read_when_the_parent_stays_open(self):
        self.assertEqual(self.compare(), (spec_check.PASS, []))


class FingerprintTests(unittest.TestCase):
    def test_question_is_left_out_wherever_it_is(self):
        middle = SPEC.replace("### 설계\n", QUESTION + "\n### 설계\n")
        for text in (middle, SPEC + "\n" + QUESTION):
            with self.subTest(text[-20:]):
                self.assertEqual(spec_check.fingerprint(text), spec_check.fingerprint(SPEC))

    def test_line_ends_and_outer_blank_lines_do_not_matter(self):
        for text in (SPEC.replace("\n", "\r\n"), SPEC.rstrip("\n"), SPEC.replace("정한다\n", "정한다  \n")):
            with self.subTest(text[:5]):
                self.assertEqual(spec_check.fingerprint(text), spec_check.fingerprint(SPEC))

    def test_question_header_inside_a_code_block_counts(self):
        text = SPEC.replace("```sh\n", "```sh\n### 확인 필요\n")
        self.assertNotEqual(spec_check.fingerprint(text), spec_check.fingerprint(SPEC))

    def test_one_letter_changes_it(self):
        self.assertNotEqual(spec_check.fingerprint(SPEC.replace("값을", "값은")), spec_check.fingerprint(SPEC))


class CommandTests(SpecCheckCase):
    def test_exit_code_and_output_of_each_outcome(self):
        self.assertEqual(self.run_main()[:2], (0, "스펙 대조: 통과\n"))
        self.gh.body = "없음"
        self.assertEqual(self.run_main()[:2], (0, "스펙 대조: 대상 아님(본문에 이슈 줄이 없다)\n"))
        self.gh.body = f"Refs #{PARENT}\n"
        code, out, _ = self.run_main()
        self.assertEqual(code, 1)
        self.assertTrue(out.startswith("스펙 대조: 어긋남\n- 이슈 줄: "), out)

    def test_unreadable_input_is_neither_pass_nor_mismatch(self):
        for part in (f"pulls/{PR}", "issues?labels", "/comments", "git/trees/", "/files"):
            with self.subTest(part):
                self.gh.fails = part
                code, out, err = self.run_main()
                self.assertEqual((code, out), (2, ""))
                self.assertIn("읽지 못함", err)

    def test_partial_lists_are_unreadable(self):
        self.gh.truncated = True
        self.assertEqual(self.run_main()[0], 2)
        self.gh.truncated, self.gh.changed_files = False, 9
        self.assertEqual(self.run_main()[0], 2)

    def test_path_is_not_read_as_a_log_command(self):
        self.gh.files.append(changed("x\n::error::y##[error]z"))
        _, out, _ = self.run_main()
        self.assertEqual(len(out.splitlines()), 2, out)
        self.assertNotIn("##[", out)

    def test_too_many_adr_files_are_unreadable(self):
        self.gh.body = self.gh.body.replace("Refs", "Closes")
        self.gh.trees["head"] = {f"docs/decisions/{number:03}-a.md": "" for number in range(spec_check.ADR_FILES_MAX + 1)}
        code, _, err = self.run_main()
        self.assertEqual(code, 2)
        self.assertIn("ADR 파일이 301개로 상한 300개를 넘는다", err)
        self.assertFalse([call for call in self.gh.calls if "?ref=head" in call[0]])

    def test_missing_gh_is_unreadable(self):
        def missing(*args, **kwargs):
            raise FileNotFoundError("gh")

        spec_check.github_api.gh = missing
        self.assertEqual(self.run_main()[0], 2)

    def test_unreadable_files_are_not_a_mismatch(self):
        self.assertEqual(self.run_main("--fingerprint", "--body-file", "/nonexistent/spec.md")[0], 2)
        saved = issue_check.DEFAULT_RULES
        self.addCleanup(setattr, issue_check, "DEFAULT_RULES", saved)
        issue_check.DEFAULT_RULES = Path("/nonexistent/rules.json")
        self.assertEqual(self.run_main()[0], 2)

    def test_calls_never_write(self):
        self.gh.body = self.gh.body.replace("Refs", "Closes")
        self.gh.trees["head"] = {"docs/decisions/047-a.md": ""}
        self.compare()
        self.assertTrue(self.gh.calls)
        for call in self.gh.calls:
            self.assertFalse([arg for arg in call if arg.startswith(("-X", "--method", "-f", "-F", "--field", "--raw-field", "--input"))], call)

    def test_fingerprint_command_prints_the_value(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "spec.md"
            path.write_text(SPEC, encoding="utf-8")
            self.assertEqual(self.run_main("--fingerprint", "--body-file", str(path))[:2], (0, spec_check.fingerprint(SPEC) + "\n"))

    def test_incomplete_arguments_are_rejected(self):
        for argv in (["--repo", REPO], ["--fingerprint"], ["--fingerprint", "--body-file", "x", "--pr", "1"], ["--repo", REPO, "--pr", "1", "--body-file", "x"]):
            with self.subTest(argv), self.assertRaises(SystemExit):
                self.run_main(*argv)


if __name__ == "__main__":
    unittest.main()
