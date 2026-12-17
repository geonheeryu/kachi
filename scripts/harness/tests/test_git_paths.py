"""git이 낸 경로를 읽는 곳(_utils.git_paths와 그것을 쓰는 스크립트)의 테스트."""

from __future__ import annotations

import os
import re
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest import mock

from helpers import SCRIPTS_DIR, UNUSUAL_DOC, Repo, git, head

import _utils
import preflight
import scope_check

# git이 따옴표로 감싸거나 줄로 읽으면 갈리는 이름
UNUSUAL_NAMES = ("docs/한글.md", "docs/빈 칸.md", "docs/탭\t이름.md", "docs/줄\n바꿈.md", 'docs/따"옴표.md', "docs/역\\슬래시.md", "docs/a -> b.md", "docs/줄\u2028구분.md")
# 개발자 PC에서 흔히 바꿔 두는 설정. 경로를 읽은 결과가 이 설정에 따라 달라지면 안 된다.
OTHER_CONFIG = "[core]\n\tquotepath = false\n[diff]\n\trenames = copies\n[status]\n\trenames = copies\n\tshowUntrackedFiles = no\n"


def each_git_config(test: unittest.TestCase):
    """기본 설정과 OTHER_CONFIG에서 한 번씩 돈다."""
    with tempfile.TemporaryDirectory() as tmp:
        other = Path(tmp) / "gitconfig"
        other.write_text(OTHER_CONFIG)
        for name, path in (("기본 설정", os.devnull), ("다른 설정", str(other))):
            with test.subTest(config=name), mock.patch.dict(os.environ, {"GIT_CONFIG_GLOBAL": path}):
                yield


class GitPathsTests(unittest.TestCase):
    def test_tracked_paths_are_read_as_they_are(self):
        for _ in each_git_config(self):
            with Repo() as repo:
                for name in UNUSUAL_NAMES:
                    repo.write(name, "x\n")
                repo.commit("names")
                self.assertEqual(set(_utils.git_paths("ls-files", "--", "docs/", cwd=repo.root)), {*UNUSUAL_NAMES, "docs/guide.md", UNUSUAL_DOC})

    def test_renamed_file_gives_both_paths(self):
        for _ in each_git_config(self):
            with Repo() as repo:
                git("mv", "docs/guide.md", "docs/새 이름.md", cwd=repo.root)
                self.assertEqual(set(_utils.git_paths("diff", "--cached", "--name-only", cwd=repo.root)), {"docs/guide.md", "docs/새 이름.md"})

    def test_name_that_is_not_utf8_can_be_printed_and_written(self):
        with Repo() as repo:
            blob = git("hash-object", "-w", "README.md", cwd=repo.root).strip()
            entry = f"100644 {blob}\t".encode() + b"docs/latin\xe9.md\n"  # macOS에는 이런 이름의 파일을 만들지 못해 인덱스에 바로 넣는다
            subprocess.run(["git", "update-index", "--index-info"], input=entry, cwd=repo.root, check=True)
            git("commit", "-q", "-m", "latin", cwd=repo.root)
            self.assertIn("docs/latin\\xe9.md", _utils.git_paths("ls-files", cwd=repo.root))
            # 작업 트리에 파일이 없어 지운 문서로 나온다
            (repo.root / "tasks/5-diff").mkdir(parents=True)
            result = repo.run_script("gen_docs_diff.py", "tasks/5-diff", head(repo))
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertIn("docs/latin\\xe9.md", (repo.root / "tasks/5-diff/docs-diff.md").read_text())
            self.assertIn("docs/latin\\xe9.md", repo.run_script("preflight.py", "--items", "git-clean").stdout)

    def test_failure_is_a_harness_error(self):
        with Repo() as repo, self.assertRaisesRegex(_utils.HarnessError, "git diff"):
            _utils.git_paths("diff", "--name-only", "없는-커밋", cwd=repo.root)


class ChangedPathsTests(unittest.TestCase):
    def test_every_kind_of_change_is_listed_with_its_real_path(self):
        for _ in each_git_config(self):
            with Repo() as repo:
                repo.write("docs/guide.md", "수정\n")
                repo.write("docs/탭\t이름.md", "x\n")
                repo.write("새 디렉터리/하위/파일.md", "x\n")
                (repo.root / "README.md").unlink()
                repo.write("scripts/새 파일.py", "x\n")
                git("add", "scripts/새 파일.py", cwd=repo.root)
                expected = {"docs/guide.md", "docs/탭\t이름.md", "새 디렉터리/", "README.md", "scripts/새 파일.py"}
                self.assertEqual(set(scope_check.changed_paths(repo.root)), expected)

    def test_renamed_file_is_listed_by_its_new_path_only(self):
        for _ in each_git_config(self):
            with Repo() as repo:
                git("mv", "src/domain/rule.txt", "docs/a -> b.txt", cwd=repo.root)
                git("mv", "docs/guide.md", "docs/새 이름.md", cwd=repo.root)
                repo.write("README.md", "수정\n")
                self.assertEqual(sorted(scope_check.changed_paths(repo.root)), ["README.md", "docs/a -> b.txt", "docs/새 이름.md"])

    def test_copied_file_is_listed_like_any_new_file(self):
        for _ in each_git_config(self):
            with Repo() as repo:
                repo.write("docs/사본.md", "guide\n")
                repo.write("docs/guide.md", "guide\n한 줄 더\n")  # 원본도 바뀌어야 git이 복사로 본다
                git("add", "-A", cwd=repo.root)
                self.assertEqual(sorted(scope_check.changed_paths(repo.root)), ["docs/guide.md", "docs/사본.md"])

    def test_rename_seen_only_in_the_working_tree_is_listed_by_its_new_path(self):
        with Repo() as repo:
            (repo.root / "src/domain/rule.txt").rename(repo.root / "docs/옮긴 규칙.txt")
            git("add", "-N", "docs/옮긴 규칙.txt", cwd=repo.root)
            self.assertEqual(scope_check.changed_paths(repo.root), ["docs/옮긴 규칙.txt"])

    def test_clean_tree_has_no_paths(self):
        with Repo() as repo:
            self.assertEqual(scope_check.changed_paths(repo.root), [])


class ScopeTests(unittest.TestCase):
    def outside(self, change, scope: list[str]) -> list[str]:
        with Repo() as repo:
            change(repo)
            return scope_check.outside_scope(repo.root, scope)

    def test_scope_that_names_an_unusual_file_matches_it(self):
        for name in UNUSUAL_NAMES:
            with self.subTest(name=name):
                self.assertEqual(self.outside(lambda repo: repo.write(name, "x\n"), [name]), [])

    def test_arrow_in_a_name_is_not_read_as_a_rename(self):
        self.assertEqual(self.outside(lambda repo: repo.write("out -> docs/x.md", "x\n"), ["docs/"]), ["out -> docs/"])

    def test_frozen_paths_are_listed_whole(self):
        with Repo() as repo:
            baseline = head(repo)
            repo.write("src/domain/새 규칙.txt", "x\n")
            repo.write("src/domain/rule.txt", "수정\n")
            repo.write("docs/밖.md", "x\n")
            self.assertEqual(sorted(scope_check.frozen_touched(repo.root, ["src/domain/"], baseline)), ["src/domain/rule.txt", "src/domain/새 규칙.txt"])


class CleanTreeTests(unittest.TestCase):
    def test_message_names_the_changed_paths(self):
        with Repo() as repo:
            repo.write("README.md", "수정\n")
            repo.write("docs/새 문서.md", "x\n")
            self.assertEqual(preflight.check_clean_tree(repo.root), (False, "커밋되지 않은 변경: README.md, docs/새 문서.md"))


class OnlyGitPathsReadsPathsTests(unittest.TestCase):
    """경로를 내는 git 명령을 git_paths 밖에서 부르면 줄로 읽게 된다. 새 스크립트가 같은 결함을 다시 만들지 못하게 막는다."""

    PATH_COMMAND = re.compile(r"--name-only|--name-status|--porcelain|ls-files")
    # _utils.py는 git_paths를 정의하는 곳이다. review_gate.py는 설치된 뒤 혼자 도는 사본이라 _utils를 쓰지 못하고 직접 -z로 읽는다.
    EXEMPT = {"_utils.py", "githooks/review_gate.py"}

    def test_path_commands_appear_only_in_git_paths_calls(self):
        found = []
        for source in sorted(SCRIPTS_DIR.rglob("*.py")):
            rel = source.relative_to(SCRIPTS_DIR).as_posix()
            if rel.startswith("tests/") or rel in self.EXEMPT:
                continue
            for number, line in enumerate(source.read_text(encoding="utf-8").split("\n"), 1):
                if self.PATH_COMMAND.search(line) and "git_paths(" not in line:
                    found.append(f"{rel}:{number}")
        self.assertEqual(found, [])


if __name__ == "__main__":
    unittest.main()
