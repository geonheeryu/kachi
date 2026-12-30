from __future__ import annotations

import contextlib
import io
import unittest
from unittest import mock

import helpers  # noqa: F401  스크립트 디렉터리를 import 경로에 넣는다

import issue_check

RULES = issue_check.load_rules(issue_check.DEFAULT_RULES)
TRACKED = [
    "docs/README.md",
    "scripts/harness/check_docs.py",
    "scripts/harness/tests/test_check_docs.py",
]
OWNER = {"association": "OWNER", "login": "someone"}
LEDGER = {"011", "043"}

CHANGE_BODY = """### 목표
ADR 목록 검사가 대체 줄이 없는 ADR을 잡는다.

### 근거
- ADR 043
- `docs/README.md`

### 수정 범위
- `scripts/harness/check_docs.py`
- `scripts/harness/tests/test_check_docs.py`

### 완료 조건
```bash
cd scripts/harness/tests && PYTHONPATH=.. python3 -m unittest -q test_check_docs
python3 scripts/harness/check_docs.py
```

### 출처
사용자 지시
"""


def run(body: str, labels: list[str], title: str = "ADR 목록 검사가 대체 줄 누락을 잡는다", author: dict | None = OWNER):
    return issue_check.check(title, body, labels, RULES, TRACKED, LEDGER, author)


class ChangeIssueTests(unittest.TestCase):
    def test_well_formed_change_passes(self):
        self.assertEqual(run(CHANGE_BODY, ["kind:change"]), ("kind:change", []))

    def test_missing_kind_label_fails(self):
        kind, errors = run(CHANGE_BODY, [])
        self.assertIsNone(kind)
        self.assertIn("종류:", errors[0])

    def test_two_kind_labels_fail(self):
        _, errors = run(CHANGE_BODY, ["kind:change", "kind:defect"])
        self.assertIn("지금 2개", errors[0])

    def test_untrusted_author_fails_before_format(self):
        kind, errors = run(CHANGE_BODY, ["kind:change"], author={"association": "NONE", "login": "stranger"})
        self.assertIsNone(kind)
        self.assertIn("작성자", errors[0])

    def test_workflow_bot_is_trusted(self):
        _, errors = run(CHANGE_BODY, ["kind:change"], author={"association": "NONE", "login": "github-actions[bot]"})
        self.assertEqual(errors, [])

    def test_long_title_fails(self):
        _, errors = run(CHANGE_BODY, ["kind:change"], title="가" * 81)
        self.assertIn("상한 80자", errors[0])

    def test_placeholder_required_section_fails(self):
        body = CHANGE_BODY.replace("사용자 지시", "TBD")
        _, errors = run(body, ["kind:change"])
        self.assertEqual(errors, ["출처: 필수 항목이 없거나 비었다"])

    def test_angle_placeholder_fails(self):
        body = CHANGE_BODY.replace("ADR 목록 검사가 대체 줄이 없는 ADR을 잡는다.", "<목표>")
        _, errors = run(body, ["kind:change"])
        self.assertIn("목표: 필수 항목이 없거나 비었다", errors)

    def test_unknown_section_fails(self):
        _, errors = run(CHANGE_BODY + "\n### 배경\n긴 설명\n", ["kind:change"])
        self.assertIn("배경: kind:change의 항목이 아니다", errors)

    def test_empty_optional_section_fails(self):
        _, errors = run(CHANGE_BODY + "\n### 참고 위치\n없음\n", ["kind:change"])
        self.assertIn("참고 위치: 선택 항목이 비었다", errors[0])

    def test_missing_path_fails_and_new_path_passes(self):
        missing = CHANGE_BODY.replace("- `scripts/harness/check_docs.py`", "- `scripts/harness/nothing.py`")
        _, errors = run(missing, ["kind:change"])
        self.assertIn("수정 범위: `scripts/harness/nothing.py`에 맞는 추적 파일이 없다", errors[0])
        marked = CHANGE_BODY.replace("- `scripts/harness/check_docs.py`", "- `scripts/harness/nothing.py` (신규)")
        self.assertEqual(run(marked, ["kind:change"])[1], [])

    def test_directory_and_glob_paths_pass(self):
        body = CHANGE_BODY.replace("- `scripts/harness/check_docs.py`", "- `scripts/harness/`\n- `scripts/harness/tests/*.py`")
        self.assertEqual(run(body, ["kind:change"])[1], [])

    def test_unknown_adr_fails(self):
        _, errors = run(CHANGE_BODY.replace("- ADR 043", "- ADR 099"), ["kind:change"])
        self.assertIn("근거: ADR 099의 행이 docs/decisions/README.md의 ADR 목록에 없다", errors)

    def test_archived_adr_in_ledger_passes_without_local_file(self):
        self.assertEqual(run(CHANGE_BODY.replace("- ADR 043", "- ADR 011"), ["kind:change"])[1], [])

    def test_ledger_numbers_read_rows_of_decisions_readme(self):
        import tempfile
        from pathlib import Path

        with tempfile.TemporaryDirectory() as tmp:
            ledger = Path(tmp) / "docs" / "decisions" / "README.md"
            ledger.parent.mkdir(parents=True)
            ledger.write_text("| [011. a](https://github.com/o/r/blob/main/decisions/011-a.md) | x |\n| 문서 | y |\n", encoding="utf-8")
            self.assertEqual(issue_check.ledger_numbers(Path(tmp)), {"011"})

    def test_ledger_numbers_ignore_rows_in_root_readme(self):
        import tempfile
        from pathlib import Path

        with tempfile.TemporaryDirectory() as tmp:
            (Path(tmp) / "README.md").write_text("| [011. a](./docs/decisions/011-a.md) | x |\n", encoding="utf-8")
            self.assertEqual(issue_check.ledger_numbers(Path(tmp)), set())

    def test_acceptance_needs_one_block_with_allowed_commands(self):
        two_blocks = CHANGE_BODY.replace("### 출처", "```bash\n./gradlew test\n```\n\n### 출처")
        self.assertIn("정확히 하나", run(two_blocks, ["kind:change"])[1][0])
        bad_prefix = CHANGE_BODY.replace("python3 scripts/harness/check_docs.py", "curl https://example.com")
        self.assertIn("허용 접두어로 시작하지 않는 명령 `curl https://example.com`", run(bad_prefix, ["kind:change"])[1][0])

    def test_literal_only_acceptance_fails(self):
        body = CHANGE_BODY.replace(
            "cd scripts/harness/tests && PYTHONPATH=.. python3 -m unittest -q test_check_docs\npython3 scripts/harness/check_docs.py",
            "rg -q ADR_FILE scripts/harness/check_docs.py",
        )
        self.assertIn("리터럴 확인", run(body, ["kind:change"])[1][0])

    def test_needs_confirmation_blocks_start(self):
        body = CHANGE_BODY + "\n### 확인 필요\n- 검사를 pre-commit에도 걸까\n"
        _, errors = run(body, ["kind:change"])
        self.assertEqual(errors, ["확인 필요: 사용자의 답을 받기 전에는 착수할 수 없다. 답을 반영한 뒤 항목을 지운다"])

    def test_needs_confirmation_without_dash_also_blocks_start(self):
        for line in ("* 검사를 pre-commit에도 걸까", "1. 검사를 pre-commit에도 걸까", "검사를 pre-commit에도 걸까"):
            with self.subTest(line=line):
                _, errors = run(CHANGE_BODY + f"\n### 확인 필요\n{line}\n", ["kind:change"])
                self.assertIn("확인 필요: 줄마다 `- `로 시작한다", errors)
                self.assertIn("확인 필요: 사용자의 답을 받기 전에는 착수할 수 없다. 답을 반영한 뒤 항목을 지운다", errors)

    def test_section_with_one_angle_line_among_content_passes(self):
        body = CHANGE_BODY.replace("사용자 지시", "사용자 지시\n<https://github.com/o/r/pull/12>")
        self.assertEqual(run(body, ["kind:change"])[1], [])

    def test_dash_only_section_is_empty(self):
        body = CHANGE_BODY.replace("사용자 지시", "-")
        self.assertEqual(run(body, ["kind:change"])[1], ["출처: 필수 항목이 없거나 비었다"])

    def test_path_line_without_a_path_fails(self):
        body = CHANGE_BODY.replace("- `scripts/harness/tests/test_check_docs.py`", "- #56")
        self.assertIn("수정 범위: `#56`에서 경로를 찾지 못했다", run(body, ["kind:change"])[1][0])

    def test_header_inside_code_block_is_not_a_section(self):
        body = CHANGE_BODY.replace("python3 scripts/harness/check_docs.py", "python3 scripts/harness/check_docs.py\n### 배경")
        self.assertEqual(run(body, ["kind:change"])[1], [])


class DefectAndSignalTests(unittest.TestCase):
    DEFECT = """### 현재 동작
`check_docs.py`가 042 행 누락을 통과시킨다.

### 기대 동작
목록에 없는 ADR 파일을 위반으로 낸다. 근거는 `docs/README.md`.

### 재현
재현 수단 없음: 검사 코드가 없다

### 근거
- ADR 043

### 수정 범위
- `scripts/harness/check_docs.py`

### 완료 조건
```bash
python3 scripts/harness/check_docs.py
```

### 출처
사용자 지시
"""

    SIGNAL = """### 신호
```json
{"class": "main-ci-failure", "signature": "ci.yml/test/x", "run_url": "https://github.com/o/r/actions/runs/1", "commit": "abc", "job": "test", "step": "Run tests"}
```

### 증거
로그 발췌

### 발생
최초 2026-12-19, 1회
"""

    def test_defect_with_no_reproduction_reason_passes(self):
        self.assertEqual(run(self.DEFECT, ["kind:defect"], title="ADR 목록 검사가 042 누락을 통과시킴")[1], [])

    def test_defect_reproduction_needs_block_or_reason(self):
        body = self.DEFECT.replace("재현 수단 없음: 검사 코드가 없다", "직접 돌려 보면 된다")
        self.assertIn("재현:", run(body, ["kind:defect"])[1][0])

    def test_defect_reproduction_rejects_empty_block_and_empty_reason(self):
        for text in ("```bash\n```", "재현 수단 없음:"):
            with self.subTest(text=text):
                body = self.DEFECT.replace("재현 수단 없음: 검사 코드가 없다", text)
                self.assertIn("재현:", run(body, ["kind:defect"])[1][0])

    def test_signal_evidence_folded_in_details_passes(self):
        title = "[signal:main-ci-failure] test: NotificationDispatchServiceTest"
        bot = {"association": "NONE", "login": "github-actions[bot]"}
        body = self.SIGNAL.replace("로그 발췌", "<details>\n로그 발췌\n</details>")
        self.assertEqual(run(body, ["kind:signal"], title=title, author=bot)[1], [])

    def test_signal_passes_and_checks_title_and_keys(self):
        title = "[signal:main-ci-failure] test: NotificationDispatchServiceTest"
        bot = {"association": "NONE", "login": "github-actions[bot]"}
        self.assertEqual(run(self.SIGNAL, ["kind:signal"], title=title, author=bot)[1], [])
        self.assertIn("신호 class `unknown`", run(self.SIGNAL, ["kind:signal"], title="[signal:unknown] x: y", author=bot)[1][0])
        missing_key = self.SIGNAL.replace(', "step": "Run tests"', "")
        self.assertIn("신호: 키가", run(missing_key, ["kind:signal"], title=title, author=bot)[1][0])


class ParentIssueTests(unittest.TestCase):
    PARENT = """### 목표
루프가 `ready` 이슈를 PR까지 만든다.

### 근거
- ADR 043

### 단계
- 하네스: 본문이 바뀐 이슈에서 ready 레이블 떼기 #87
- 워크플로: ready 이슈를 실행하는 loop-run 워크플로

### 완료 조건 요약
단계의 PR이 모두 병합된다.

### 출처
사용자 지시
"""
    LAST_STAGE = "- 워크플로: ready 이슈를 실행하는 loop-run 워크플로"

    def test_stages_with_and_without_number_pass(self):
        self.assertEqual(run(self.PARENT, ["kind:parent"]), ("kind:parent", []))

    def test_parent_without_stages_fails(self):
        body = self.PARENT.replace("### 단계\n- 하네스: 본문이 바뀐 이슈에서 ready 레이블 떼기 #87\n" + self.LAST_STAGE + "\n\n", "")
        self.assertEqual(run(body, ["kind:parent"])[1], ["단계: 필수 항목이 없거나 비었다"])

    def test_checkbox_stage_fails(self):
        for mark in ("[ ]", "[x]"):
            with self.subTest(mark=mark):
                body = self.PARENT.replace(self.LAST_STAGE, self.LAST_STAGE.replace("- ", f"- {mark} ", 1))
                self.assertIn("체크박스가 있다", run(body, ["kind:parent"])[1][0])

    def test_stage_line_without_layer_fails(self):
        for line in ("- ready 이슈를 실행하는 loop-run 워크플로", "  - 워크플로: 하위 설명", "워크플로: ready 이슈 실행", "- 워크플로:"):
            with self.subTest(line=line):
                body = self.PARENT.replace(self.LAST_STAGE, self.LAST_STAGE + "\n" + line)
                self.assertIn("`- <계층>: <단계 제목>` 꼴이 아니다", run(body, ["kind:parent"])[1][0])

    def test_placeholder_stage_line_fails(self):
        cases = {
            "- <계층>: <단계 제목>": "계층, 단계 제목",
            "- 하네스: <단계 제목>": "단계 제목",
            "- <계층>: 검사기 정리": "계층",
            "- 하네스: 검사기 #<N>": "번호",
            "- 하네스: 검사기 #<하위 이슈 번호>": "번호",
            "- 하네스: 검사기 #<N>.": "번호",
        }
        for line, parts in cases.items():
            with self.subTest(line=line):
                body = self.PARENT.replace(self.LAST_STAGE, self.LAST_STAGE + "\n" + line)
                self.assertEqual(run(body, ["kind:parent"])[1], [f"단계: `{line}`의 {parts} 자리에 `<...>` 자리표시자가 남아 있다"])

    def test_angle_brackets_inside_stage_title_pass(self):
        for line in ("- 도메인: Result<T> 반환으로 바꿈", "- 코어: `Map<K, V>` 직렬화 정리 #120"):
            with self.subTest(line=line):
                body = self.PARENT.replace(self.LAST_STAGE, self.LAST_STAGE + "\n" + line)
                self.assertEqual(run(body, ["kind:parent"])[1], [])

    def test_single_stage_fails(self):
        body = self.PARENT.replace(self.LAST_STAGE + "\n", "")
        self.assertEqual(run(body, ["kind:parent"])[1], ["단계: 1줄로 하한 2줄보다 적다. 단계가 하나면 kind:change나 kind:defect로 쓴다"])


class MilestoneTests(unittest.TestCase):
    MISSING = {"state": "open", "milestone": None}

    def test_open_issue_without_milestone_fails(self):
        for kind in ("kind:change", "kind:defect", "kind:parent"):
            with self.subTest(kind=kind):
                self.assertIn("마일스톤:", issue_check.milestone_errors(self.MISSING, kind, RULES)[0])

    def test_open_issue_with_milestone_passes(self):
        issue = {"state": "open", "milestone": {"state": "open"}}
        self.assertEqual(issue_check.milestone_errors(issue, "kind:change", RULES), [])

    def test_open_issue_in_closed_milestone_fails(self):
        issue = {"state": "open", "milestone": {"state": "closed"}}
        self.assertEqual(len(issue_check.milestone_errors(issue, "kind:change", RULES)), 1)

    def test_closed_issue_and_signal_are_not_checked(self):
        self.assertEqual(issue_check.milestone_errors({"state": "closed", "milestone": None}, "kind:change", RULES), [])
        self.assertEqual(issue_check.milestone_errors(self.MISSING, "kind:signal", RULES), [])
        self.assertEqual(issue_check.milestone_errors(self.MISSING, None, RULES), [])

    def test_command_reports_missing_milestone(self):
        issue = {"title": "ADR 목록 검사가 대체 줄 누락을 잡는다", "body": CHANGE_BODY, "labels": [{"name": "kind:change"}], "author_association": "OWNER", "user": {"login": "someone"}}
        for milestone, code in ((None, 1), ({"state": "open"}, 0)):
            with self.subTest(milestone=milestone), mock.patch.object(issue_check, "fetch_issue", return_value={**issue, "state": "open", "milestone": milestone}), contextlib.redirect_stdout(io.StringIO()) as out:
                self.assertEqual(issue_check.main(["--repo", "o/r", "--issue", "7"]), code)
                self.assertEqual("마일스톤:" in out.getvalue(), code == 1)


class OutputTests(unittest.TestCase):
    def test_label_changes_keep_one_format_label(self):
        self.assertEqual(issue_check.label_changes({"format:invalid", "kind:change"}, True), (["format:ok"], ["format:invalid"]))
        self.assertEqual(issue_check.label_changes({"format:ok"}, True), ([], []))

    def test_own_comment_ignores_imitation(self):
        comments = [
            {"id": 1, "user": {"login": "github-actions[bot]"}, "body": issue_check.MARKER + "\nold"},
            {"id": 2, "user": {"login": "stranger"}, "body": issue_check.MARKER + "\nfake"},
        ]
        self.assertEqual(issue_check.find_own_comment(comments)["id"], 1)

    def test_render_lists_errors(self):
        text = issue_check.render("kind:change", ["출처: 필수 항목이 없거나 비었다"])
        self.assertTrue(text.startswith(issue_check.MARKER))
        self.assertIn("위반", text)
        self.assertIn("- 출처: 필수 항목이 없거나 비었다", text)


class ApplyTests(unittest.TestCase):
    def setUp(self):
        self.calls: list[tuple[str, ...]] = []
        self.saved = (issue_check.github_api.gh, issue_check.github_api.issue_comments)
        issue_check.github_api.issue_comments = lambda repo, number: []

    def tearDown(self):
        issue_check.github_api.gh, issue_check.github_api.issue_comments = self.saved

    def fake_gh(self, fail_on: str):
        def gh(path, *args, stdin=None, check=True):
            self.calls.append((path, *args))
            if fail_on in path:
                raise RuntimeError("API 오류")
            return ""
        return gh

    def test_failed_comment_leaves_no_format_ok(self):
        issue_check.github_api.gh = self.fake_gh(fail_on="/comments")
        with self.assertRaises(RuntimeError):
            issue_check.apply("o/r", 7, {"format:ok", "kind:change"}, "kind:change", ["출처: 필수 항목이 없거나 비었다"])
        self.assertEqual(self.calls[0], ("repos/o/r/issues/7/labels/format%3Aok", "-X", "DELETE"))
        self.assertFalse(any(call[0].endswith("/labels") for call in self.calls))

    def test_new_label_is_added_after_the_comment(self):
        issue_check.github_api.gh = self.fake_gh(fail_on="never")
        issue_check.apply("o/r", 7, {"format:invalid"}, "kind:change", [])
        self.assertEqual([call[0] for call in self.calls], ["repos/o/r/issues/7/labels/format%3Ainvalid", "repos/o/r/issues/7/comments", "repos/o/r/issues/7/labels"])

    def test_comment_lists_at_most_fifty_errors(self):
        text = issue_check.render("kind:change", [f"오류 {n}" for n in range(60)])
        self.assertIn("- 오류 49", text)
        self.assertNotIn("- 오류 50", text)
        self.assertIn("- 그 밖에 10건", text)


STAGE_SPEC = """<!-- stage-spec -->
### 단계
문서: ADR 049(봇 요약의 모양, 결과 필드, 확인 단계의 세부)

### 수정 범위
- `docs/decisions/049-봇-요약.md` (신규)
- `docs/README.md`

### 설계
- 049가 바꾸는 절에 `> ADR 049로 대체` 줄만 더한다

### 완료 조건
```sh
python3 scripts/harness/check_docs.py
cd scripts/harness/tests && PYTHONPATH=.. python3 -m unittest -q
git diff --quiet "$(git merge-base origin/main HEAD)" -- scripts/ .github/
```

### 변경 금지 사항
- 동작을 바꾸지 않는다.
"""


class StageSpecTests(unittest.TestCase):
    def errors(self, body: str) -> list[str]:
        return issue_check.check_stage_spec(body, RULES, TRACKED, LEDGER)

    def only_error(self, body: str, expected: str) -> None:
        errors = self.errors(body)
        self.assertEqual(len(errors), 1, errors)
        self.assertIn(expected, errors[0])

    def with_stage(self, line: str) -> str:
        return STAGE_SPEC.replace("문서: ADR 049(봇 요약의 모양, 결과 필드, 확인 단계의 세부)", line)

    def command(self, path: str) -> tuple[int, str]:
        import contextlib
        import io

        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            code = issue_check.main(["--stage-spec", "--body-file", path])
        return code, out.getvalue()

    def test_well_formed_spec_passes(self):
        self.assertEqual(self.errors(STAGE_SPEC), [])

    def test_spec_without_marker_on_first_line_fails(self):
        self.only_error(STAGE_SPEC.replace("<!-- stage-spec -->\n", ""), "표지: 첫 줄이")
        self.only_error("설명\n" + STAGE_SPEC, "표지: 첫 줄이")
        self.only_error("\n" + STAGE_SPEC, "표지: 첫 줄이")

    def test_each_required_section_is_needed(self):
        for name in ("단계", "수정 범위", "설계", "완료 조건"):
            with self.subTest(name):
                errors = self.errors(STAGE_SPEC.replace(f"### {name}\n", f"### {name} 메모\n"))
                self.assertEqual(errors, [f"{name} 메모: 단계 스펙의 항목이 아니다", f"{name}: 필수 항목이 없거나 비었다"])

    def test_empty_required_section_fails(self):
        self.only_error(STAGE_SPEC.replace("- 049가 바꾸는 절에 `> ADR 049로 대체` 줄만 더한다", "TBD"), "설계: 필수 항목이 없거나 비었다")

    def test_issue_section_is_not_a_spec_section(self):
        self.only_error(STAGE_SPEC + "\n### 근거\n- `docs/README.md`\n", "근거: 단계 스펙의 항목이 아니다")

    def test_every_optional_section_is_allowed(self):
        body = STAGE_SPEC + "\n### 실행 조건\n- docker\n\n### 병합 전 확인\n- 실행 기록\n\n### 병합 뒤 확인\n- 다음 PR의 실행\n"
        self.assertEqual(self.errors(body), [])

    def test_empty_optional_section_fails(self):
        self.only_error(STAGE_SPEC + "\n### 실행 조건\n없음\n", "실행 조건: 선택 항목이 비었다")

    def test_stage_copied_from_parent_with_dash_fails(self):
        self.only_error(self.with_stage("- 문서: ADR 049"), "단계: 앞의 `- `를 뗀다")

    def test_stage_with_pull_request_number_fails(self):
        self.only_error(self.with_stage("문서: ADR 049 #126"), "단계: 줄 끝의 ` #126`을 뗀다")

    def test_stage_without_layer_or_with_two_lines_fails(self):
        self.only_error(self.with_stage("ADR 049를 쓴다"), "꼴이 아니다")
        self.only_error(self.with_stage("문서: <단계 제목>"), "꼴이 아니다")
        self.only_error(self.with_stage("문서: ADR 049\n문서: ADR 050"), "한 줄이어야 한다(지금 2줄)")

    def test_untracked_path_needs_new_mark(self):
        self.only_error(STAGE_SPEC.replace(" (신규)", ""), "수정 범위: `docs/decisions/049-봇-요약.md`에 맞는 추적 파일이 없다")

    def test_acceptance_rules_apply(self):
        command = "python3 scripts/harness/check_docs.py"
        self.only_error(STAGE_SPEC.replace(command, "make test"), "허용 접두어로 시작하지 않는 명령 `make test`")
        self.only_error(STAGE_SPEC.replace("\n### 변경 금지 사항", "\n```sh\nls\n```\n\n### 변경 금지 사항"), "정확히 하나여야 한다(지금 2개)")

    def test_literal_only_acceptance_fails(self):
        start, end = STAGE_SPEC.index("```sh\n") + 6, STAGE_SPEC.index("```\n\n### 변경")
        self.only_error(STAGE_SPEC[:start] + "rg -q 049 docs/README.md\n" + STAGE_SPEC[end:], "리터럴 확인")

    def test_needs_confirmation_is_the_only_error_of_a_question(self):
        self.only_error(STAGE_SPEC + "\n### 확인 필요\n- 옛 줄을 지울지\n", "사용자의 답을 받기 전에는")

    def test_length_limit_counts_the_whole_spec(self):
        limit = RULES["stageSpec"]["bodyMax"]
        room = limit - len(STAGE_SPEC.strip())
        filled = STAGE_SPEC.replace("줄만 더한다", "줄만 더한다" + "가" * room)
        self.assertEqual(self.errors(filled), [])
        self.only_error(filled.replace("줄만 더한다", "줄만 더한다가"), f"길이: {limit + 1}자로 상한 {limit}자를 넘는다")

    def test_length_is_the_same_with_crlf_line_ends(self):
        limit = RULES["stageSpec"]["bodyMax"]
        filled = STAGE_SPEC.replace("줄만 더한다", "줄만 더한다" + "가" * (limit - len(STAGE_SPEC.strip())))
        self.assertEqual(self.errors(filled.replace("\n", "\r\n")), [])

    def test_command_exit_code_and_output(self):
        import tempfile
        from pathlib import Path

        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "spec.md"
            path.write_text(STAGE_SPEC, encoding="utf-8")
            code, text = self.command(str(path))
            self.assertEqual(code, 0, text)
            self.assertIn("통과", text)
            self.assertNotIn("이슈 이벤트마다", text)
            path.write_text(STAGE_SPEC.replace("문서: ADR", "- 문서: ADR"), encoding="utf-8")
            code, text = self.command(str(path))
            self.assertEqual(code, 1)
            self.assertIn("- 단계: 앞의 `- `를 뗀다", text)

    def test_command_rejects_other_modes(self):
        import contextlib
        import io

        for extra in ([], ["--body-file", "x", "--repo", "o/r"], ["--body-file", "x", "--kind", "kind:change"]):
            with self.subTest(extra), contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
                issue_check.main(["--stage-spec", *extra])


if __name__ == "__main__":
    unittest.main()
