from __future__ import annotations

import json
import unittest

from helpers import UNUSUAL_DOC, Repo, git, sh

import check_docs


class GlobTests(unittest.TestCase):
    def test_single_star_does_not_cross_slash(self):
        self.assertTrue(check_docs.glob_to_regex("docs/*.md").match("docs/a.md"))
        self.assertFalse(check_docs.glob_to_regex("docs/*.md").match("docs/sub/a.md"))

    def test_double_star_crosses_slash(self):
        self.assertTrue(check_docs.glob_to_regex("docs/**/*.md").match("docs/a.md"))
        self.assertTrue(check_docs.glob_to_regex("docs/**/*.md").match("docs/x/y/a.md"))

    def test_exact_path(self):
        self.assertTrue(check_docs.glob_to_regex("README.md").match("README.md"))
        self.assertFalse(check_docs.glob_to_regex("README.md").match("docs/README.md"))

    def test_line_count(self):
        self.assertEqual(check_docs.line_count(""), 0)
        self.assertEqual(check_docs.line_count("a\nb\n"), 2)
        self.assertEqual(check_docs.line_count("a\nb"), 2)


class ProseTests(unittest.TestCase):
    def test_inline_example_in_bullet_fails(self):
        errors = check_docs.prose_line_errors("d.md", "- 규칙이다. 예: `a/b/`.\n")
        self.assertEqual(len(errors), 1)
        self.assertIn("d.md:1 인라인 `예:`", errors[0])

    def test_example_sub_bullet_passes(self):
        text = "- 규칙이다.\n  - 예: `a/b/`\n"
        self.assertEqual(check_docs.prose_line_errors("d.md", text), [])

    def test_example_inside_code_block_and_table_is_ignored(self):
        text = "```text\n규칙. 예: x\n```\n| 열 | 설명 |\n| --- | --- |\n| a | 값. 예: `x` |\n"
        self.assertEqual(check_docs.prose_line_errors("d.md", text), [])

    def test_table_cell_with_three_sentences_fails(self):
        text = "| 용어 | 설명 |\n| --- | --- |\n| a | 정의다. 구별이다. 흐름이다. |\n"
        errors = check_docs.prose_line_errors("d.md", text)
        self.assertEqual(len(errors), 1)
        self.assertIn("d.md:3 표 셀에 문장이 셋 이상", errors[0])

    def test_table_cell_with_two_sentences_and_code_periods_passes(self):
        text = "| 용어 | 설명 |\n| --- | --- |\n| a | 정의(`x.y.z`)다. 버전 1.0은 구별이다. |\n"
        self.assertEqual(check_docs.prose_line_errors("d.md", text), [])


class AdrReferenceTests(unittest.TestCase):
    def errors(self, rel, text):
        return check_docs.adr_reference_errors([rel], lambda _: text)

    def test_number_and_path_in_current_doc_fail(self):
        text = "첫 줄\n근거는 ADR 012에 있다.\n[결정](decisions/012-x.md)\nADR-034\n"
        errors = self.errors("docs/guide.md", text)
        self.assertEqual([e.split(" ")[0] for e in errors], ["docs/guide.md:2", "docs/guide.md:3", "docs/guide.md:4"])

    def test_archive_url_and_number_after_korean_fail(self):
        text = "[배경](https://github.com/geonheeryu/kachi-adr-archive/blob/main/043-x.md)\n결정은ADR 012\n_ADR 012_\n"
        self.assertEqual(len(self.errors("docs/guide.md", text)), 3)

    def test_ledger_link_and_word_without_number_pass(self):
        text = "[ADR 목록](decisions/README.md)\nADR 규칙\n`adr:NNN`\n"
        self.assertEqual(self.errors("docs/README.md", text), [])

    def test_decision_and_experiment_records_are_ignored(self):
        self.assertEqual(self.errors("docs/decisions/012-x.md", "ADR 011을 대체한다.\n"), [])
        self.assertEqual(self.errors("experiments/x/README.md", "ADR 011의 실험\n"), [])


class EmDashTests(unittest.TestCase):
    DASH = check_docs.EM_DASH

    def test_added_line_numbers_reads_every_hunk(self):
        patch = "--- a/x\n+++ b/x\n@@ -1 +1,2 @@\n-old\n+new\n+next\n@@ -9,0 +11 @@\n+tail\n"
        self.assertEqual(check_docs.added_line_numbers(patch), [1, 2, 11])

    def test_only_added_lines_are_checked(self):
        text = f"옛 줄{self.DASH}\n새 줄{self.DASH}\n"
        errors = check_docs.em_dash_errors("d.md", text, [2], set())
        self.assertEqual(len(errors), 1)
        self.assertIn("d.md:2 줄표", errors[0])

    def test_code_and_quotation_in_doc_are_ignored(self):
        text = f'```\na {self.DASH} b\n```\n`a {self.DASH} b`\n근거: "a {self.DASH} b"\n'
        self.assertEqual(check_docs.em_dash_errors("d.md", text, [1, 2, 3, 4, 5], set()), [])

    def test_quotation_over_lines_is_ignored_and_keeps_line_numbers(self):
        text = f'근거: "a\nb {self.DASH} c"\n줄{self.DASH}\n'
        errors = check_docs.em_dash_errors("d.md", text, [1, 2, 3], set())
        self.assertEqual(len(errors), 1)
        self.assertIn("d.md:3 줄표", errors[0])

    def test_unclosed_quote_does_not_hide_next_paragraph(self):
        text = f'길이는 5"다\n\n줄{self.DASH} "인용"\n'
        self.assertEqual(len(check_docs.em_dash_errors("d.md", text, [3], set())), 1)

    def test_unclosed_quote_does_not_hide_next_row_or_item(self):
        for mark in ("| ", "- ", "1. "):
            with self.subTest(mark=mark):
                text = f'{mark}길이 5"\n{mark}줄{self.DASH} "인용"\n'
                self.assertEqual(len(check_docs.em_dash_errors("d.md", text, [1, 2], set())), 1)

    def test_only_experiment_data_is_exempt(self):
        data = ("results/a.md", "raw/a.yml", "goldset/a.md", "result-query-plans.md")
        source = ("README.md", "build.gradle.kts", "docker-compose.yml", "schema.sql", "src/main/A.kt", "scripts/run.sh")
        self.assertEqual([p for p in data + source if check_docs.EXPERIMENT_DATA.match(f"experiments/e/{p}")], list(data))

    def test_quotation_in_source_is_checked(self):
        text = f'val title = "a {self.DASH} b"\n'
        self.assertEqual(len(check_docs.em_dash_errors("A.kt", text, [1], set())), 1)


class AdrLedgerTests(unittest.TestCase):
    FILES = ["docs/decisions/001-a.md", "docs/decisions/002-b.md"]

    def check(self, texts: dict[str, str], files: list[str] | None = None) -> list[str]:
        return check_docs.adr_ledger_errors(self.FILES if files is None else files, texts.get)

    def test_no_adr_files_skips_check(self):
        self.assertEqual(self.check({}, files=["docs/a.md"]), [])

    def test_every_file_has_row_and_marked_supersession_passes(self):
        texts = {
            "docs/decisions/README.md": "| [001. a](./001-a.md) | 결정(일부 ADR 002로 대체) |\n"
            "| [002. b](002-b.md) | 결정 |\n",
            "docs/decisions/001-a.md": "# 001\n\n## 절\n\n> ADR 002로 대체\n",
        }
        self.assertEqual(self.check(texts), [])

    def test_ledger_outside_decisions_is_not_read(self):
        texts = {"README.md": "| [001. a](./docs/decisions/001-a.md) | 결정 |\n| [002. b](./docs/decisions/002-b.md) | 결정 |\n"}
        self.assertEqual(self.check(texts), ["docs/decisions/README.md가 없습니다: ADR 목록을 docs/decisions/README.md에 두세요"])

    def test_link_is_resolved_from_ledger_directory(self):
        texts = {
            "docs/decisions/README.md": "| [001. a](./docs/decisions/001-a.md) | 결정 |\n"
            "| [002. b](../decisions/002-b.md) | 결정 |\n",
        }
        self.assertEqual(self.check(texts), ["docs/decisions/README.md:1 ADR 001의 링크 ./docs/decisions/001-a.md에 파일이 없습니다: 파일 이름이나 보관 저장소 URL로 고치세요"])

    def test_missing_row_fails(self):
        texts = {"docs/decisions/README.md": "| [001. a](./001-a.md) | 결정 |\n"}
        errors = self.check(texts)
        self.assertEqual(len(errors), 1)
        self.assertIn("ADR 002의 행이 없습니다", errors[0])

    def test_link_to_missing_file_fails(self):
        texts = {
            "docs/decisions/README.md": "| [001. a](./001-old.md) | 결정 |\n"
            "| [002. b](./002-b.md) | 결정 |\n",
        }
        self.assertIn("파일이 없습니다", self.check(texts)[0])

    def test_archived_row_with_url_passes_without_local_file(self):
        texts = {
            "docs/decisions/README.md": "| [001. a](./001-a.md) | 결정 |\n"
            "| [002. b](./002-b.md) | 결정 |\n"
            "| [000. z](https://github.com/o/archive/blob/main/decisions/000-z.md) | 결정(ADR 001로 대체) |\n",
        }
        self.assertEqual(self.check(texts), [])

    def test_superseded_without_mark_fails(self):
        texts = {
            "docs/decisions/README.md": "| [001. a](./001-a.md) | 결정(ADR 002로 대체) |\n"
            "| [002. b](./002-b.md) | 결정 |\n",
            "docs/decisions/001-a.md": "# 001\n\n~~옛 결정~~ ADR 002에서 폐지.\n",
        }
        errors = self.check(texts)
        self.assertEqual(len(errors), 1)
        self.assertIn("docs/decisions/001-a.md에 `> ADR 002으로 대체` 줄이 없습니다", errors[0])

    def test_supersession_written_in_another_form_fails(self):
        texts = {
            "docs/decisions/README.md": "| [001. a](./001-a.md) | 결정(ADR 002, 003으로 대체) |\n"
            "| [002. b](./002-b.md) | 결정 |\n",
        }
        errors = self.check(texts)
        self.assertEqual(len(errors), 1)
        self.assertIn("ADR 001의 요약 끝 대체 표기가 정한 꼴이 아닙니다", errors[0])

    def test_two_files_with_one_number_fail(self):
        files = ["docs/decisions/001-a.md", "docs/decisions/001-b.md", "docs/decisions/002-b.md"]
        texts = {
            "docs/decisions/README.md": "| [001. a](./001-a.md) | 결정 |\n"
            "| [002. b](./002-b.md) | 결정 |\n",
        }
        self.assertEqual(self.check(texts, files=files), ["ADR 001의 파일이 둘 이상입니다(docs/decisions/001-a.md, docs/decisions/001-b.md): 번호를 하나만 쓰세요"])

    def test_successor_without_row_and_duplicate_row_fail(self):
        texts = {
            "docs/decisions/README.md": "| [001. a](./001-a.md) | 결정(ADR 009로 대체) |\n"
            "| [002. b](./002-b.md) | 결정 |\n"
            "| [002. b](./002-b.md) | 결정 |\n",
            "docs/decisions/001-a.md": "# 001\n\n> ADR 009로 대체\n",
        }
        errors = self.check(texts)
        self.assertTrue(any("ADR 002의 행이 둘입니다" in e for e in errors))
        self.assertTrue(any("ADR 009의 행이 없습니다" in e for e in errors))


class AdrMarkTests(unittest.TestCase):
    FILES = ["docs/decisions/001-a.md"]

    def check(self, text: str, existing: set[str]) -> list[str]:
        return check_docs.adr_mark_errors(self.FILES, {"docs/decisions/001-a.md": text}.get, lambda rel: rel in existing)

    def test_marks_pointing_to_existing_paths_pass(self):
        text = "# 001\n\n> 미구현. 이슈 #55. 지금 동작은 prompts/issue-create.md\n\n## 절\n\n> 현행: `docs/a.md:12`\n"
        self.assertEqual(self.check(text, {"prompts/issue-create.md", "docs/a.md"}), [])

    def test_mark_pointing_to_missing_path_fails(self):
        errors = self.check("# 001\n\n> 현행: docs/gone.md\n", set())
        self.assertEqual(len(errors), 1)
        self.assertIn("docs/decisions/001-a.md:3 표시가 가리키는 docs/gone.md이 없습니다", errors[0])

    def test_malformed_mark_fails(self):
        errors = self.check("# 001\n\n> 미구현. 지금 동작은 docs/a.md\n", {"docs/a.md"})
        self.assertIn("표시 줄의 꼴이 다릅니다", errors[0])

    def test_mark_inside_code_block_is_ignored(self):
        self.assertEqual(self.check("# 001\n\n```\n> 현행: docs/gone.md\n```\n", set()), [])

    def test_indented_mark_is_reported_as_indented(self):
        errors = self.check("# 001\n\n- 결정\n  > 현행: docs/a.md\n", {"docs/a.md"})
        self.assertEqual(errors, ["docs/decisions/001-a.md:4 표시 줄이 들여 쓰여 있습니다: 들여쓰지 않고 문서나 절의 제목 바로 아래에 두세요"])

    def test_mark_path_with_dot_slash_prefix_passes(self):
        self.assertEqual(self.check("# 001\n\n> 현행: ./docs/a.md\n", {"docs/a.md"}), [])


class CliTests(unittest.TestCase):
    def setUp(self):
        self.repo = Repo()

    def tearDown(self):
        self.repo.cleanup()

    def test_ok_fixture_passes(self):
        result = self.repo.run_script("check_docs.py")
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_tracked_doc_outside_allowlist_fails(self):
        self.repo.write("notes/stray.md", "x\n")
        self.repo.commit("stray")
        result = self.repo.run_script("check_docs.py")
        self.assertEqual(result.returncode, 1)
        self.assertIn("notes/stray.md", result.stderr)

    def test_line_limit_fails(self):
        self.repo.write("AGENTS.md", "1\n2\n3\n4\n")
        self.repo.commit("agents")
        result = self.repo.run_script("check_docs.py")
        self.assertEqual(result.returncode, 1)
        self.assertIn("AGENTS.md 4줄 (상한 3)", result.stderr)

    def test_staged_new_doc_not_in_head_allowlist_fails(self):
        self.repo.write("notes/new.md", "x\n")
        git("add", "notes/new.md", cwd=self.repo.root)
        result = self.repo.run_script("check_docs.py", "--staged")
        self.assertEqual(result.returncode, 1)
        self.assertIn("HEAD 허용 목록", result.stderr)

    def test_staged_new_doc_matching_glob_passes(self):
        self.repo.write("docs/adr/0001-x.md", "x\n")
        git("add", "docs/adr/0001-x.md", cwd=self.repo.root)
        result = self.repo.run_script("check_docs.py", "--staged")
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_widening_allowlist_in_same_commit_still_fails(self):
        cfg = json.loads((self.repo.root / "scripts/doc-paths.json").read_text())
        cfg["allowed"].append("notes/*.md")
        self.repo.write("scripts/doc-paths.json", json.dumps(cfg))
        self.repo.write("notes/new.md", "x\n")
        git("add", "-A", cwd=self.repo.root)
        result = self.repo.run_script("check_docs.py", "--staged")
        self.assertEqual(result.returncode, 1)

    def test_prose_exempt_glob_skips_file(self):
        cfg = json.loads((self.repo.root / "scripts/doc-paths.json").read_text())
        cfg["proseExempt"] = ["docs/adr/*.md"]
        self.repo.write("scripts/doc-paths.json", json.dumps(cfg))
        self.repo.write("docs/adr/0001-x.md", "- 결정이다. 예: `x`.\n")
        self.repo.write("docs/guide.md", "- 규칙이다. 예: `x`.\n")
        self.repo.commit("prose")
        result = self.repo.run_script("check_docs.py")
        self.assertEqual(result.returncode, 1)
        self.assertIn("docs/guide.md:1", result.stderr)
        self.assertNotIn("docs/adr/0001-x.md", result.stderr)

    def test_staged_prose_violation_fails(self):
        self.repo.write("docs/guide.md", "| a | b |\n| --- | --- |\n| x | 하나. 둘. 셋. |\n")
        git("add", "docs/guide.md", cwd=self.repo.root)
        result = self.repo.run_script("check_docs.py", "--staged")
        self.assertEqual(result.returncode, 1)
        self.assertIn("docs/guide.md:3 표 셀", result.stderr)

    def test_staged_adr_reference_fails(self):
        self.repo.write("docs/guide.md", "근거는 ADR 012에 있다.\n")
        git("add", "docs/guide.md", cwd=self.repo.root)
        result = self.repo.run_script("check_docs.py", "--staged")
        self.assertEqual(result.returncode, 1)
        self.assertIn("docs/guide.md:1 현행 문서가 ADR을 가리킵니다", result.stderr)

    def test_staged_em_dash_fails_only_on_added_line(self):
        self.repo.write("docs/guide.md", f"옛 줄 {check_docs.EM_DASH} 설명\n")
        self.repo.commit("old")
        self.repo.write("docs/guide.md", f"옛 줄 {check_docs.EM_DASH} 설명\n새 줄 {check_docs.EM_DASH} 설명\n")
        git("add", "docs/guide.md", cwd=self.repo.root)
        result = self.repo.run_script("check_docs.py", "--staged")
        self.assertEqual(result.returncode, 1)
        self.assertIn("docs/guide.md:2 줄표", result.stderr)
        self.assertNotIn("docs/guide.md:1 ", result.stderr)

    def test_staged_rename_keeps_existing_em_dash(self):
        body = "".join(f"줄 {n}\n" for n in range(20))
        self.repo.write("docs/old.md", f"{body}옛 줄 {check_docs.EM_DASH} 설명\n")
        self.repo.commit("old")
        git("mv", "docs/old.md", "docs/새 이름.md", cwd=self.repo.root)
        result = self.repo.run_script("check_docs.py", "--staged")
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_staged_em_dash_in_experiment_data_is_ignored(self):
        self.repo.write("experiments/e/results/review.md", f"| 기사 {check_docs.EM_DASH} 제목 |\n")
        self.repo.write("experiments/e/README.md", f"결과 {check_docs.EM_DASH} 설명\n")
        git("add", "experiments", cwd=self.repo.root)
        result = self.repo.run_script("check_docs.py", "--staged")
        self.assertIn("experiments/e/README.md:1 줄표", result.stderr)
        self.assertNotIn("results/review.md:1 줄표", result.stderr)

    def test_staged_file_not_in_utf8_does_not_stop_check(self):
        for name in ("page.html", "tool"):
            (self.repo.root / name).write_bytes("한글\n".encode("euc-kr"))
            git("add", name, cwd=self.repo.root)
        result = self.repo.run_script("check_docs.py", "--staged")
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_merge_commit_does_not_check_em_dash(self):
        root = self.repo.root
        self.repo.write("docs/guide.md", "처음\n")
        self.repo.commit("base")
        git("switch", "-q", "-c", "work", cwd=root)
        self.repo.write("docs/guide.md", "작업\n")
        self.repo.commit("work")
        git("switch", "-q", "-", cwd=root)
        self.repo.write("docs/guide.md", f"본류 {check_docs.EM_DASH} 설명\n")
        self.repo.commit("main")
        git("switch", "-q", "work", cwd=root)
        self.assertNotEqual(sh(["git", "merge", "-q", "-"], root).returncode, 0)
        self.repo.write("docs/guide.md", f"본류 {check_docs.EM_DASH} 설명\n작업\n")
        git("add", "docs/guide.md", cwd=root)
        result = self.repo.run_script("check_docs.py", "--staged")
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_staged_new_doc_with_unusual_name_outside_allowlist_fails(self):
        for name in ("notes/한글.md", "notes/빈 칸.md", "notes/탭\t이름.md", "notes/줄\n바꿈.md", 'notes/따"옴표.md'):
            with self.subTest(name=name), Repo() as repo:
                repo.write(name, "x\n")
                git("add", "-A", cwd=repo.root)
                result = repo.run_script("check_docs.py", "--staged")
                self.assertEqual(result.returncode, 1, result.stderr)
                self.assertIn("HEAD 허용 목록", result.stderr)

    def test_renaming_a_doc_out_of_the_allowlist_fails(self):
        (self.repo.root / "notes").mkdir()
        git("mv", "docs/guide.md", "notes/옮김.md", cwd=self.repo.root)
        result = self.repo.run_script("check_docs.py", "--staged")
        self.assertEqual(result.returncode, 1, result.stderr)
        self.assertIn("notes/옮김.md", result.stderr)

    def test_new_doc_copied_from_an_allowed_doc_fails_whatever_the_rename_setting(self):
        git("config", "diff.renames", "copies", cwd=self.repo.root)
        body = (self.repo.root / "docs/guide.md").read_text()
        self.repo.write("notes/copy.md", body)
        self.repo.write("docs/guide.md", body + "한 줄 더\n")  # 원본도 바뀌어야 git이 복사로 본다
        git("add", "-A", cwd=self.repo.root)
        self.assertIn("C100", git("diff", "--cached", "--name-status", cwd=self.repo.root))
        result = self.repo.run_script("check_docs.py", "--staged")
        self.assertEqual(result.returncode, 1, result.stderr)
        self.assertIn("notes/copy.md", result.stderr)

    def test_staged_removal_of_a_doc_outside_the_allowlist_passes(self):
        self.repo.write("notes/stray.md", "x\n")
        self.repo.commit("stray")
        git("rm", "-q", "notes/stray.md", cwd=self.repo.root)
        result = self.repo.run_script("check_docs.py", "--staged")
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_tracked_doc_with_unusual_name_outside_allowlist_fails(self):
        self.repo.write("notes/한글.md", "x\n")
        self.repo.commit("stray")
        result = self.repo.run_script("check_docs.py")
        self.assertEqual(result.returncode, 1)
        self.assertIn("notes/한글.md", result.stderr)

    def test_staged_prose_violation_in_unusual_name_fails(self):
        self.repo.write(UNUSUAL_DOC, "| a | b |\n| --- | --- |\n| x | 하나. 둘. 셋. |\n")
        git("add", "-A", cwd=self.repo.root)
        result = self.repo.run_script("check_docs.py", "--staged")
        self.assertEqual(result.returncode, 1)
        self.assertIn(f"{UNUSUAL_DOC}:3 표 셀", result.stderr)

    def test_staged_ledger_change_is_checked(self):
        self.repo.write("docs/decisions/README.md", "| [001. a](001-a.md) | 결정 |\n")
        self.repo.write("docs/decisions/001-a.md", "# 001\n")
        self.repo.commit("adr")
        self.repo.write("docs/decisions/README.md", "| [001. a](001-old.md) | 결정 |\n")
        git("add", "docs/decisions/README.md", cwd=self.repo.root)
        result = self.repo.run_script("check_docs.py", "--staged")
        self.assertEqual(result.returncode, 1)
        self.assertIn("docs/decisions/README.md:1 ADR 001의 링크 001-old.md에 파일이 없습니다", result.stderr)

    def test_mark_pointing_to_an_untracked_path_fails(self):
        self.repo.write("docs/decisions/README.md", "| [001. a](001-a.md) | 결정 |\n")
        self.repo.write("docs/decisions/001-a.md", "# 001\n\n> 현행: docs/새문서.md\n")
        self.repo.commit("adr")
        self.repo.write("docs/새문서.md", "x\n")
        result = self.repo.run_script("check_docs.py")
        self.assertEqual(result.returncode, 1)
        self.assertIn("표시가 가리키는 docs/새문서.md이 없습니다", result.stderr)

    def test_mark_pointing_to_a_file_deleted_in_the_working_tree_fails(self):
        self.repo.write("docs/decisions/README.md", "| [001. a](001-a.md) | 결정 |\n")
        self.repo.write("docs/decisions/001-a.md", "# 001\n\n> 현행: docs/guide.md\n")
        self.repo.commit("adr")
        (self.repo.root / "docs/guide.md").unlink()
        result = self.repo.run_script("check_docs.py")
        self.assertEqual(result.returncode, 1)
        self.assertIn("표시가 가리키는 docs/guide.md이 없습니다", result.stderr)

    def test_missing_config_exit_2(self):
        (self.repo.root / "scripts/doc-paths.json").unlink()
        result = self.repo.run_script("check_docs.py")
        self.assertEqual(result.returncode, 2)


if __name__ == "__main__":
    unittest.main()
