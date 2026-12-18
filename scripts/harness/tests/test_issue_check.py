from __future__ import annotations

import unittest

import helpers  # noqa: F401  스크립트 디렉터리를 import 경로에 넣는다

import issue_check

RULES = issue_check.load_rules(issue_check.DEFAULT_RULES)
TRACKED = [
    "docs/README.md",
    "docs/decisions/043-문서-층과-adr-수명.md",
    "scripts/harness/check_docs.py",
    "scripts/harness/tests/test_check_docs.py",
]
OWNER = {"association": "OWNER", "login": "someone"}
LEDGER = {"011", "043"}

CHANGE_BODY = """### 끝 상태
ADR 목록 검사가 대체 줄이 없는 ADR을 잡는다.

### 근거
- ADR 043
- `docs/README.md`

### 수정 범위
- `scripts/harness/check_docs.py`
- `scripts/harness/tests/test_check_docs.py`

### 수용 기준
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
        self.assertEqual(errors, ["필수 칸 `출처`이 없거나 비었다"])

    def test_angle_placeholder_fails(self):
        body = CHANGE_BODY.replace("ADR 목록 검사가 대체 줄이 없는 ADR을 잡는다.", "<끝 상태>")
        _, errors = run(body, ["kind:change"])
        self.assertIn("필수 칸 `끝 상태`이 없거나 비었다", errors)

    def test_unknown_section_fails(self):
        _, errors = run(CHANGE_BODY + "\n### 배경\n긴 설명\n", ["kind:change"])
        self.assertIn("칸 `배경`은 kind:change의 칸이 아니다", errors)

    def test_empty_optional_section_fails(self):
        _, errors = run(CHANGE_BODY + "\n### 참고 위치\n없음\n", ["kind:change"])
        self.assertIn("선택 칸 `참고 위치`이 비었다", errors[0])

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
        self.assertIn("근거: ADR 099의 행이 README.md의 ADR 목록에 없다", errors)

    def test_archived_adr_in_ledger_passes_without_local_file(self):
        self.assertEqual(run(CHANGE_BODY.replace("- ADR 043", "- ADR 011"), ["kind:change"])[1], [])

    def test_ledger_numbers_read_rows(self):
        import tempfile
        from pathlib import Path

        with tempfile.TemporaryDirectory() as tmp:
            readme = Path(tmp) / "README.md"
            readme.write_text("| [011. a](https://github.com/o/r/blob/main/decisions/011-a.md) | x |\n| 문서 | y |\n", encoding="utf-8")
            self.assertEqual(issue_check.ledger_numbers(readme), {"011"})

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

    def test_open_questions_block_start(self):
        body = CHANGE_BODY + "\n### 열린 질문\n- 검사를 pre-commit에도 걸까\n"
        _, errors = run(body, ["kind:change"])
        self.assertEqual(errors, ["열린 질문: 답을 받기 전에는 착수할 수 없다. 답을 반영한 뒤 칸을 지운다"])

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

### 수용 기준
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

    def test_signal_passes_and_checks_title_and_keys(self):
        title = "[signal:main-ci-failure] test: NotificationDispatchServiceTest"
        bot = {"association": "NONE", "login": "github-actions[bot]"}
        self.assertEqual(run(self.SIGNAL, ["kind:signal"], title=title, author=bot)[1], [])
        self.assertIn("신호 class `unknown`", run(self.SIGNAL, ["kind:signal"], title="[signal:unknown] x: y", author=bot)[1][0])
        missing_key = self.SIGNAL.replace(', "step": "Run tests"', "")
        self.assertIn("신호: 키가", run(missing_key, ["kind:signal"], title=title, author=bot)[1][0])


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
        text = issue_check.render("kind:change", ["필수 칸 `출처`이 없거나 비었다"])
        self.assertTrue(text.startswith(issue_check.MARKER))
        self.assertIn("위반", text)
        self.assertIn("- 필수 칸 `출처`이 없거나 비었다", text)


if __name__ == "__main__":
    unittest.main()
