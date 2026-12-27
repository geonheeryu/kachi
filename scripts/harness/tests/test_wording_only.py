from __future__ import annotations

import contextlib
import io
import os
import unittest

import wording_only
from helpers import Repo, git, head

MAIN = "app/src/main/kotlin/A.kt"
TEST = "app/src/test/kotlin/ATest.kt"
IMPORT = "import org.junit.jupiter.api.DisplayName\n"
RAW = '"""'


def verdict(old, new, path=MAIN):
    return wording_only.compare(path, old.encode("utf-8"), new.encode("utf-8"))


class VerdictAssertions:
    def assert_same(self, cases, path=MAIN):
        for name, old, new in cases:
            with self.subTest(name):
                self.assertEqual(verdict(old, new, path), (path, True, ""))
                self.assertEqual(verdict(new, old, path), (path, True, ""))

    def assert_changed(self, cases, path=MAIN):
        for name, old, new in cases:
            with self.subTest(name):
                self.assertEqual(verdict(old, new, path), (path, False, wording_only.CHANGED_CODE))
                self.assertEqual(verdict(new, old, path), (path, False, wording_only.CHANGED_CODE))

    def assert_unreadable(self, cases, path=MAIN):
        for name, old, new in cases:
            with self.subTest(name):
                for result in (verdict(old, new, path), verdict(new, old, path)):
                    self.assertFalse(result.same)
                    self.assertTrue(result.reason.startswith("읽지 못함: "), result.reason)


class CompareTests(VerdictAssertions, unittest.TestCase):
    def test_comment_changes_are_same(self):
        self.assert_same([
            ("KDoc의 문장과 줄 수", "/** a */\nclass A\n", "/**\n * b\n *\n * c\n */\nclass A\n"),
            ("줄 끝 주석", "val a = 1 // x\n", "val a = 1 // y\n"),
            ("줄 끝 주석을 윗줄로", "val a = 1 // x\n", "// x\nval a = 1\n"),
            ("줄 끝 주석 삭제", "val a = 1 // x\n", "val a = 1\n"),
            ("중첩 주석", "/* a /* b */ c */\nf()\n", "/* d */\nf()\n"),
            ("주석 안의 따옴표", 'f() // "\ng()\n', "f() // '\ng()\n"),
            ("주석 모양이 든 문자열 뒤의 주석", 'val a = "http://a" // x\n', 'val a = "http://a" // y\n'),
            ("문자 리터럴 뒤의 주석", "val a = '\"' // x\n", "val a = '\"' // y\n"),
            ("중첩 문자열 템플릿 뒤의 주석", 'val a = "${ if (b) "//" else "}" }" // x\n', 'val a = "${ if (b) "//" else "}" }" // y\n'),
            ("raw string 뒤의 주석", f'val a = {RAW}\n"/*"{RAW}"\n// x\n', f'val a = {RAW}\n"/*"{RAW}"\n// y\n'),
            ("나눗셈과 곱셈 사이의 주석 줄", "val a = b /\n// x\n* c\n", "val a = b /\n* c\n"),
            ("빈 줄", "f()\ng()\n", "f()\n\ng()\n"),
        ])

    def test_code_changes_are_different(self):
        self.assert_changed([
            ("값", "val a = 1 // x\n", "val a = 2 // x\n"),
            ("문자열 안의 //", 'val a = "http://a"\n', 'val a = "http://b"\n'),
            ("raw string 안의 주석 모양", f"val a = {RAW}\n// a\n{RAW}\n", f"val a = {RAW}\n// b\n{RAW}\n"),
            ("raw string 안의 빈 줄", f"val a = {RAW}\na\n{RAW}\n", f"val a = {RAW}\na\n\n{RAW}\n"),
            ("raw string 안의 줄 끝 공백", f"val a = {RAW}\na\n{RAW}\n", f"val a = {RAW}\na \n{RAW}\n"),
            ("문자열 템플릿의 식", 'val a = "${b + 1}"\n', 'val a = "${b + 2}"\n'),
            ("코드를 주석으로", "f()\ng()\n", "f()\n// g()\n"),
            ("중첩 주석이 코드를 포함", "/* a */\nf()\n/* b */\n", "/* a /* */\nf()\n/* b */ */\n"),
            ("return 뒤의 줄바꿈", "if (d) return // a\nsend(d)\n", "if (d) return send(d)\n"),
            ("뺄셈을 두 줄로", "var r = a - b\n", "var r = a\n- b\n"),
            ("들여쓰기", "  f()\n", "    f()\n"),
            ("파일 어노테이션 추가", "package a\n", '@file:JvmName("A")\n\npackage a\n'),
            ("파일 어노테이션의 값", '@file:JvmName("A")\n', '@file:JvmName("B")\n'),
            ("어노테이션의 값", "@Order(1)\nclass A\n", "@Order(2)\nclass A\n"),
        ])

    def test_directive_comments_are_compared_as_code(self):
        for directive in ("//language=SQL", "// language = SQL", "//noinspection UnstableApiUsage", "// @formatter:off", "// ktlint-disable no-wildcard-imports", "// detekt:disable", "// spotless:off", "// NOSONAR", "/** @Suppress */"):
            self.assert_changed([
                (f"{directive} 추가", "f()\n", f"{directive}\nf()\n"),
                (f"{directive}를 다른 주석으로", f"{directive}\nf()\n", "// a\nf()\n"),
                (f"{directive}의 자리", f"{directive}\nf()\ng()\n", f"f()\n{directive}\ng()\n"),
            ])
            self.assert_same([(f"{directive} 옆의 주석", f"{directive}\nf()\n// a\n", f"{directive}\nf()\n// b\n")])

    def test_unreadable_text_is_different(self):
        self.assert_unreadable([
            ("닫지 않은 주석", "/* a */\nf()\n", "/* a\nf()\n"),
            ("코드 사이의 블록 주석", "if (d) return\nsend(d)\n", "if (d) return /* a\n b */ send(d)\n"),
            ("CR 뒤의 코드", "// a\nf()\n", "// a\r g()\nf()\n"),
            ("줄 구분 문자 뒤의 코드", "// a\nf()\n", "// a\u2028 g()\nf()\n"),
            ("글자의 방향을 바꾸는 문자", "// a\nf()\n", "// a\u202e\nf()\n"),
            ("NUL", "f() // a\n", "f() // \0\n"),
            ("식 안의 주석", 'val x = "${ 1 /* }" // */ + 1 }"\n', 'val x = "${ 1 /* }" // */ + 41 }"\n'),
            ("식 안의 문자 리터럴", "val x = \"${ '}' }\" // a\n", "val x = \"${ '}' }\" // b\n"),
            ("$$ 문자열", f'val x = $${RAW}${{ {RAW} // }}{RAW}; f()\n', f'val x = $${RAW}${{ {RAW} // }}{RAW}; g()\n'),
            ("식 안의 $$ 문자열", 'val x = "${ $$"${" }"; f() // a\n', 'val x = "${ $$"${" }"; g() // a\n'),
            ("문자열 안의 $와 백틱", 'val x = "$`a"b` // "; f()\n', 'val x = "$`a"b` // "; g()\n'),
            ("닫지 않은 문자열", 'val x = "a\n', 'val x = "b\n'),
            ("#!로 시작하는 줄", "#! /*\nfun f() = 1\n// */\n", "#! /*\nfun f() = 2\n// */\n"),
        ])

    def test_file_that_is_not_utf8_is_different(self):
        result = wording_only.compare(MAIN, b"// a\n", b"// \xff\n")
        self.assertEqual(result, (MAIN, False, "읽지 못함: UTF-8이 아님"))


class DisplayNameTests(VerdictAssertions, unittest.TestCase):
    def test_name_in_test_source_is_same(self):
        case = [("이름", IMPORT + '@DisplayName("a")\nfun t() {}\n', IMPORT + '@DisplayName("b")\nfun t() {}\n')]
        self.assert_same(case, TEST)
        self.assert_same(case, "src/test/kotlin/ATest.kt")

    def test_name_outside_test_source_is_different(self):
        case = [("이름", IMPORT + '@DisplayName("a")\nclass A\n', IMPORT + '@DisplayName("b")\nclass A\n')]
        for path in (MAIN, "app/src/realTest/kotlin/ATest.kt", "app/mysrc/test/ATest.kt"):
            self.assert_changed(case, path)

    def test_name_without_junit_import_is_different(self):
        for name, header in (("import 없음", ""), ("다른 import", "import a.DisplayName\n"), ("주석 안의 import", f"/*\n{IMPORT}*/\n"), ("문자열 안의 import", f"val x = {RAW}\n{IMPORT}{RAW}\n")):
            self.assert_changed([(name, header + '@DisplayName("a")\nclass A\n', header + '@DisplayName("b")\nclass A\n')], TEST)

    def test_name_that_the_test_reads_is_different(self):
        for name, header in (
            ("이름 순서로 실행", "@TestMethodOrder(MethodOrderer.DisplayName::class)\n"),
            ("이름을 읽는 인자", "fun f(info: TestInfo) = g(info.displayName)\n"),
            ("JUnit의 이름을 가리는 선언", "annotation class DisplayName(val v: String)\n"),
        ):
            self.assert_changed([(name, IMPORT + header + '@DisplayName("a")\nclass A\n', IMPORT + header + '@DisplayName("b")\nclass A\n')], TEST)

    def test_other_test_changes_are_different(self):
        self.assert_changed([(name, IMPORT + old, IMPORT + new) for name, old, new in [
            ("이름의 식", '@DisplayName("a")\nfun t() {}\n', '@DisplayName("a${f()}")\nfun t() {}\n'),
            ("이름을 상수로", '@DisplayName("a")\nfun t() {}\n', "@DisplayName(NAME)\nfun t() {}\n"),
            ("이름 추가", "fun t() {}\n", '@DisplayName("a")\nfun t() {}\n'),
            ("테스트 끄기", "@Test\nfun t() {}\n", "@Disabled\n@Test\nfun t() {}\n"),
            ("다른 어노테이션의 값", '@Tag("a")\nfun t() {}\n', '@Tag("b")\nfun t() {}\n'),
            ("이름이 비슷한 어노테이션", '@MyDisplayName("a")\nfun t() {}\n', '@MyDisplayName("b")\nfun t() {}\n'),
            ("백틱 함수 이름", "fun `a`() {}\n", "fun `b`() {}\n"),
            ("문자열 안의 DisplayName", f'val x = {RAW}\n@DisplayName("a")\n{RAW}\n', f'val x = {RAW}\n@DisplayName("b")\n{RAW}\n'),
        ]], TEST)


class JudgeTests(unittest.TestCase):
    def setUp(self):
        self.repo = Repo()
        self.addCleanup(self.repo.cleanup)
        self.repo.write(MAIN, "// a\nf()\n")
        self.repo.commit("add A")
        git("checkout", "-q", "-b", "work", cwd=self.repo.root)

    def run_main(self, base="main"):
        self.repo.commit("change")
        out = io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(out):
            code = wording_only.main(["--base", base, "--head", "work", "--root", str(self.repo.root)])
        return code, out.getvalue().splitlines()

    def test_comment_change_passes(self):
        self.repo.write(MAIN, "// b\nf()\n")
        self.assertEqual(self.run_main(), (0, [f"같음 {MAIN}", "바뀐 파일 1개, 주석과 테스트 이름만 바뀐 파일 1개"]))

    def test_one_other_file_fails_the_whole_change(self):
        self.repo.write(MAIN, "// b\nf()\n")
        self.repo.write("docs/새 문서.md", "a\n")
        code, lines = self.run_main()
        self.assertEqual(code, 1)
        self.assertEqual(lines[1], "다름 docs/새 문서.md (파일을 더하거나 지우거나 종류를 바꿈)")

    def test_changed_code_fails(self):
        self.repo.write(MAIN, "// b\ng()\n")
        self.assertEqual(self.run_main()[0], 1)

    def test_other_file_types_fail(self):
        self.repo.write("README.md", "# b\n")
        self.assertEqual(self.run_main()[1][0], "다름 README.md (Kotlin 파일이 아님)")

    def test_added_removed_and_renamed_files_fail(self):
        target = self.repo.root / MAIN
        for name, change in (
            ("추가", lambda: self.repo.write("app/src/main/kotlin/B.kt", "// a\n")),
            ("이름 바꿈", lambda: target.rename(target.with_name("C.kt"))),
            ("삭제", lambda: (self.repo.root / "app/src/main/kotlin/B.kt").unlink()),
        ):
            with self.subTest(name):
                base = head(self.repo)
                change()
                code, lines = self.run_main(base=base)
                self.assertEqual(code, 1)
                self.assertTrue(all("파일을 더하거나" in line for line in lines[:-1]), lines)

    def test_changed_mode_fails(self):
        os.chmod(self.repo.root / MAIN, 0o755)
        self.assertEqual(self.run_main()[1][0], f"다름 {MAIN} (일반 파일이 아니거나 권한을 바꿈)")

    def test_symlink_fails(self):
        link = self.repo.root / "app/src/main/kotlin/L.kt"
        link.symlink_to("A.kt")
        base = self.repo.commit("add link")
        link.unlink()
        link.symlink_to("//")
        self.assertIn("일반 파일이 아니거나", self.run_main(base=base)[1][0])

    def test_changes_of_the_base_branch_are_not_counted(self):
        self.repo.write(MAIN, "// b\nf()\n")
        self.repo.commit("change")
        git("checkout", "-q", "main", cwd=self.repo.root)
        self.repo.write("README.md", "# b\n")
        self.assertEqual(self.run_main()[0], 0)

    def test_two_common_ancestors_are_not_judged(self):
        git("checkout", "-q", "main", cwd=self.repo.root)
        self.repo.write(MAIN, "// a\ng()\n")
        fix = self.repo.commit("fix code")
        git("checkout", "-q", "work", cwd=self.repo.root)
        self.repo.write("README.md", "# b\n")
        shared = self.repo.commit("shared")
        git("merge", "-q", "-s", "ours", "-m", "drop the fix", fix, cwd=self.repo.root)
        git("checkout", "-q", "main", cwd=self.repo.root)
        git("merge", "-q", "-m", "merge shared", shared, cwd=self.repo.root)
        git("checkout", "-q", "work", cwd=self.repo.root)
        self.repo.write(MAIN, "// b\nf()\n")

        self.assertEqual(self.run_main(), (2, ["판정하지 못함: 공통 조상이 2개: main, work"]))

    def test_no_change_fails(self):
        self.assertEqual(wording_only.judge(self.repo.root, "main", "work"), [])
        with contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(wording_only.main(["--base", "main", "--head", "work", "--root", str(self.repo.root)]), 1)

    def test_unknown_commit_is_a_git_failure(self):
        with contextlib.redirect_stderr(io.StringIO()):
            self.assertEqual(wording_only.main(["--base", "none", "--head", "work", "--root", str(self.repo.root)]), 2)


if __name__ == "__main__":
    unittest.main()
