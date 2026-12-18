from __future__ import annotations

import ast
import re
import unittest
from pathlib import Path

TESTS = Path(__file__).resolve().parent
INDEX = TESTS.parents[2] / "docs" / "리뷰봇.md"
TEST_NAME = re.compile(r"`(test_\w+\.py)::(\w+)`")


def test_names(path: Path) -> set[str]:
    tree = ast.parse(path.read_text(encoding="utf-8"))
    return {node.name for node in ast.walk(tree) if isinstance(node, ast.FunctionDef) and node.name.startswith("test_")}


class ReviewBotIndexTests(unittest.TestCase):
    def test_every_named_test_exists(self):
        named = TEST_NAME.findall(INDEX.read_text(encoding="utf-8"))
        self.assertTrue(named)
        missing = []
        for file, name in named:
            path = TESTS / file
            if not path.is_file() or name not in test_names(path):
                missing.append(f"{file}::{name}")
        self.assertEqual(missing, [])


if __name__ == "__main__":
    unittest.main()
