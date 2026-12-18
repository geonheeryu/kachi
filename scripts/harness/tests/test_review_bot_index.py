from __future__ import annotations

import ast
import re
import tempfile
import unittest
from pathlib import Path

TESTS = Path(__file__).resolve().parent
INDEX = TESTS.parents[2] / "docs" / "리뷰봇.md"
TEST_NAME = re.compile(r"`(test_\w+\.py)::(\w+)`")


def collected_tests(path: Path) -> set[str]:
    """unittest가 모으는 이름, 곧 클래스 바로 아래의 `test_` 메서드만 돌려준다."""
    tree = ast.parse(path.read_text(encoding="utf-8"))
    return {
        node.name
        for cls in ast.walk(tree)
        if isinstance(cls, ast.ClassDef)
        for node in cls.body
        if isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef)) and node.name.startswith("test_")
    }


class ReviewBotIndexTests(unittest.TestCase):
    def test_every_named_test_exists(self):
        text = INDEX.read_text(encoding="utf-8")
        named = TEST_NAME.findall(text)
        self.assertTrue(named)
        self.assertEqual(text.count("::"), len(named), "`파일::테스트` 꼴이 아닌 `::` 표기가 있습니다")
        missing = []
        for file, name in named:
            path = TESTS / file
            if not path.is_file() or name not in collected_tests(path):
                missing.append(f"{file}::{name}")
        self.assertEqual(missing, [])

    def test_module_function_is_not_a_test(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "test_sample.py"
            path.write_text("def test_helper():\n    pass\n\nclass T:\n    def test_case(self):\n        pass\n", encoding="utf-8")
            self.assertEqual(collected_tests(path), {"test_case"})


if __name__ == "__main__":
    unittest.main()
