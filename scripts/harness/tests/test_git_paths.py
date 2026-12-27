"""git이 낸 경로를 읽는 곳(_utils.git_paths와 그것을 쓰는 스크립트)의 테스트."""

from __future__ import annotations

import os
import re
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest import mock

from helpers import SCRIPTS_DIR, UNUSUAL_DOC, Repo, git

import _utils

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
            path = next(p for p in _utils.git_paths("ls-files", cwd=repo.root) if "latin" in p)
            self.assertEqual(path.encode("utf-8"), b"docs/latin\\xe9.md")

    def test_failure_is_a_harness_error(self):
        with Repo() as repo, self.assertRaisesRegex(_utils.HarnessError, "git diff"):
            _utils.git_paths("diff", "--name-only", "없는-커밋", cwd=repo.root)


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
