"""2단 검토 워크플로의 결과 스키마, 측정 값 step, job 사이의 값 연결을 검사한다.

워크플로는 YAML 라이브러리 없이 줄로 읽는다. step은 id로 찾고, run 블록은 GitHub처럼 셸에 넘겨 실행한다.
"""

from __future__ import annotations

import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

import pr_review
from helpers import SCRIPTS_DIR

ROOT = SCRIPTS_DIR.parent.parent
WORKFLOW = (ROOT / ".github" / "workflows" / "pr-review.yml").read_text(encoding="utf-8").split("\n")
COMMON = (ROOT / ".agents" / "pr-review-common.md").read_text(encoding="utf-8")
EXECUTION_FILE = "claude-execution-output.json"
USAGE_KEYS = ("model", "turns", "subtype", "cost")


def indent(line: str) -> int:
    return len(line) - len(line.lstrip(" "))


def children(lines: list[str], start: int) -> list[str]:
    """start 줄보다 깊게 들여 쓴 바로 뒤의 줄들. 빈 줄은 블록 안에 든다."""
    base = indent(lines[start])
    end = start + 1
    while end < len(lines) and (not lines[end].strip() or indent(lines[end]) > base):
        end += 1
    while end > start + 1 and not lines[end - 1].strip():
        end -= 1
    return lines[start + 1:end]


def key_line(lines: list[str], key: str, depth: int | None = None) -> int:
    """`key:`로 시작하는 첫 줄의 번호. depth를 주면 그 들여쓰기의 줄만 본다. 목록 항목의 `- key:`도 찾는다."""
    for number, line in enumerate(lines):
        stripped = line.strip().removeprefix("- ")
        if (stripped == f"{key}:" or stripped.startswith(f"{key}: ")) and (depth is None or indent(line) == depth):
            return number
    raise AssertionError(f"{key}: 줄이 없다")


def value(lines: list[str], key: str) -> str:
    line = lines[key_line(lines, key)]
    return line.split(":", 1)[1].strip()


def mapping(lines: list[str], key: str, depth: int | None = None) -> dict[str, str]:
    """`key:` 아래 한 단계의 `이름: 값` 줄. 주석 줄은 뺀다."""
    found = key_line(lines, key, depth)
    body = children(lines, found)
    inner = min(indent(line) for line in body if line.strip())
    pairs = {}
    for line in body:
        if indent(line) == inner and not line.strip().startswith("#"):
            name, _, rest = line.strip().partition(":")
            pairs[name] = rest.strip().strip('"')
    return pairs


def block(lines: list[str], key: str) -> str:
    """`key: |` 블록의 글. 블록의 들여쓰기를 걷어 낸다."""
    found = key_line(lines, key)
    if value(lines, key) != "|":
        raise AssertionError(f"{key}: 가 블록(|)이 아니다")
    body = children(lines, found)
    depth = min(indent(line) for line in body if line.strip())
    return "\n".join(line[depth:] for line in body) + "\n"


def job(name: str) -> list[str]:
    start = key_line(WORKFLOW, name, depth=2)
    return [WORKFLOW[start], *children(WORKFLOW, start)]


def step(step_id: str) -> list[str]:
    """id가 step_id인 step의 줄. `- `로 시작하는 step의 첫 줄부터 다음 step 앞까지다."""
    for number, line in enumerate(WORKFLOW):
        if line.strip().removeprefix("- ") == f"id: {step_id}":
            found = number
            break
    else:
        raise AssertionError(f"id: {step_id} step이 없다")
    start = found
    while not WORKFLOW[start].lstrip().startswith("- "):
        start -= 1
    return [WORKFLOW[start], *children(WORKFLOW, start)]


def run_lines() -> list[tuple[int, str]]:
    """모든 step의 run 글. 한 줄짜리와 블록 모두다."""
    found = []
    for number, line in enumerate(WORKFLOW):
        stripped = line.strip().removeprefix("- ")
        if not stripped.startswith("run:"):
            continue
        found.append((number + 1, stripped))
        if stripped == "run: |":
            found += [(number + 2 + offset, body) for offset, body in enumerate(children(WORKFLOW, number))]
    return found


def json_schema(step_id: str) -> dict:
    args = block(step(step_id), "claude_args")
    match = re.search(r"^--json-schema '(.*)'$", args, re.M)
    if not match:
        raise AssertionError(f"{step_id}의 claude_args에 --json-schema가 없다")
    return json.loads(match.group(1))


def result_table() -> dict[str, list[str]]:
    """.agents/pr-review-common.md "결과" 절 표의 필드와 항목 필드."""
    section = COMMON.split("\n## 결과\n", 1)[1].split("\n## ", 1)[0]
    fields = {}
    for row in re.findall(r"^\| `([a-z_]+)` \| (.*) \|$", section, re.M):
        name, text = row
        items = text.split("항목은 ", 1)[1] if "항목은 " in text else ""
        fields[name] = re.findall(r"`([a-z_]+)`", items)
    return fields


def sample(schema: dict, name: str = "") -> object:
    """스키마의 필드를 모두 채운 값."""
    kind = schema["type"]
    if kind == "object":
        return {key: sample(sub, key) for key, sub in schema["properties"].items()}
    if kind == "array":
        return [sample(schema["items"], name)]
    if kind == "integer":
        return 3
    if "enum" in schema:
        return schema["enum"][0]
    return "src/A.kt" if name == "path" else f"{name} 값"


class WorkflowSchemaTests(unittest.TestCase):
    """두 모델 단계의 결과 스키마가 지침의 "결과" 절과 같다."""

    def test_both_steps_use_the_same_schema(self):
        self.assertEqual(json_schema("claude"), json_schema("claude_fallback"))

    def test_fields_match_the_result_table(self):
        schema = json_schema("claude")
        table = result_table()
        self.assertEqual(set(schema["properties"]), set(table))
        for name in ("findings", "previous", "pre_existing"):
            with self.subTest(field=name):
                self.assertEqual(set(schema["properties"][name]["items"]["properties"]), set(table[name]))

    def test_required_fields(self):
        schema = json_schema("claude")
        table = result_table()
        self.assertEqual(set(schema["required"]), set(table))
        for name in ("findings", "pre_existing"):
            with self.subTest(field=name):
                self.assertEqual(set(schema["properties"][name]["items"]["required"]), set(table[name]))
        self.assertEqual(set(schema["properties"]["previous"]["items"]["required"]), {"id", "status"})

    def test_filled_result_shows_rule_kind_and_pre_existing_in_summary(self):
        result = sample(json_schema("claude"))
        review = pr_review.build_review(result, None, "a" * 40, {"src/A.kt"})
        summary = pr_review.render_summary(review)
        finding = next(line for line in summary.split("\n") if line.startswith("- [P0] R1-1 "))
        self.assertIn("· 규칙 rule 값", finding)
        self.assertIn("· 종류 kind 값", finding)
        pre_existing = summary.split("**원래 있던 결함**\n", 1)[1].split("\n\n", 1)[0]
        self.assertIn("- `src/A.kt:3` text 값", pre_existing)


class StepRunner(unittest.TestCase):
    """step의 run 블록을 GitHub처럼 실행한다. RUNNER_TEMP와 GITHUB_OUTPUT은 임시 경로다."""

    def setUp(self):
        self.temp = Path(tempfile.mkdtemp(prefix="pr-review-workflow-"))
        self.runner_temp = self.temp / "runner"
        self.runner_temp.mkdir()
        self.output = self.temp / "output"
        self.output.write_text("")
        self.addCleanup(shutil.rmtree, self.temp, ignore_errors=True)

    def run_step(self, step_id: str, command: list[str], env: dict | None = None) -> subprocess.CompletedProcess:
        script = self.temp / f"{step_id}.script"
        script.write_text(block(step(step_id), "run"), encoding="utf-8")
        merged = {
            "PATH": os.environ["PATH"],
            "RUNNER_TEMP": str(self.runner_temp),
            "GITHUB_OUTPUT": str(self.output),
            **(env or {}),
        }
        return subprocess.run([*command, str(script)], capture_output=True, text=True, env=merged, cwd=self.temp)


class ClearExecutionFileTests(StepRunner):
    """대체 모델 앞에서 기본 모델의 실행 기록을 지운다."""

    BASH = ["bash", "--noprofile", "--norc", "-eo", "pipefail"]

    def test_removes_the_record(self):
        record = self.runner_temp / EXECUTION_FILE
        record.write_text("[]")
        done = self.run_step("clear_execution_file", self.BASH)
        self.assertEqual(done.returncode, 0, done.stderr)
        self.assertFalse(record.exists())

    def test_succeeds_without_the_record(self):
        done = self.run_step("clear_execution_file", self.BASH)
        self.assertEqual(done.returncode, 0, done.stderr)


class UsageStepTests(StepRunner):
    """실행 기록과 모델 단계의 결과로 측정 값을 GITHUB_OUTPUT에 쓴다."""

    PRIMARY = mapping(WORKFLOW, "env", depth=0)["REVIEW_MODEL"]
    FALLBACK = mapping(WORKFLOW, "env", depth=0)["REVIEW_FALLBACK_MODEL"]

    def outcome_variables(self) -> tuple[str, str]:
        env = mapping(step("usage"), "env")
        names = {expression: name for name, expression in env.items()}
        return names["${{ steps.claude.outcome }}"], names["${{ steps.claude_fallback.outcome }}"]

    def usage(self, claude: str, fallback: str, messages: list | None = None) -> dict[str, str]:
        if messages is not None:
            (self.runner_temp / EXECUTION_FILE).write_text(json.dumps(messages))
        claude_name, fallback_name = self.outcome_variables()
        env = {**mapping(WORKFLOW, "env", depth=0), claude_name: claude, fallback_name: fallback}
        done = self.run_step("usage", [sys.executable], env)
        self.assertEqual(done.returncode, 0, done.stderr)
        lines = self.output.read_text().split("\n")
        self.assertEqual(lines[-1], "")
        pairs = [line.split("=", 1) for line in lines[:-1]]
        self.assertEqual(sorted(name for name, _ in pairs), sorted(USAGE_KEYS))
        return dict(pairs)

    def test_primary_model_with_values_from_the_last_result(self):
        messages = [
            {"type": "system", "subtype": "init"},
            {"type": "result", "subtype": "error_during_execution", "num_turns": 1, "total_cost_usd": 0.01},
            {"type": "assistant", "message": {}},
            {"type": "result", "subtype": "success", "num_turns": 12, "total_cost_usd": 0.5123},
        ]
        self.assertEqual(
            self.usage("success", "skipped", messages),
            {"model": self.PRIMARY, "turns": "12", "subtype": "success", "cost": "0.5123"},
        )

    def test_fallback_model_without_record(self):
        self.assertEqual(
            self.usage("success", "failure"),
            {"model": self.FALLBACK, "turns": "", "subtype": "", "cost": ""},
        )

    def test_skipped_primary_leaves_every_value_empty(self):
        self.assertEqual(self.usage("skipped", "skipped"), dict.fromkeys(USAGE_KEYS, ""))

    def test_values_outside_the_format_are_empty(self):
        messages = [{"type": "result", "subtype": "success\nturns=99", "num_turns": "1=2", "total_cost_usd": "1 2"}]
        self.assertEqual(
            self.usage("success", "skipped", messages),
            {"model": self.PRIMARY, "turns": "", "subtype": "", "cost": ""},
        )

    def test_cost_is_fixed_to_four_decimals(self):
        # 키는 실행 기록에 적히는 JSON 글이다
        cases = {
            "1.1494840000000002": "1.1495",
            "1.2e-03": "0.0012",
            "4e-05": "0.0000",
            "3": "3.0000",
            '"0.5"': "",
            "true": "",
            "null": "",
            "NaN": "",
            "1" + "0" * 400: "",
        }
        for raw, written in cases.items():
            with self.subTest(raw=raw):
                (self.runner_temp / EXECUTION_FILE).write_text(f'[{{"type": "result", "total_cost_usd": {raw}}}]')
                self.output.write_text("")
                self.assertEqual(self.usage("success", "skipped")["cost"], written)

    def test_unreadable_record_leaves_values_empty(self):
        (self.runner_temp / EXECUTION_FILE).write_text("{")
        self.assertEqual(
            self.usage("success", "skipped"),
            {"model": self.PRIMARY, "turns": "", "subtype": "", "cost": ""},
        )


class WiringTests(unittest.TestCase):
    """step의 조건과 job 사이의 값 연결."""

    def test_usage_runs_after_failures(self):
        self.assertIn("always()", value(step("usage"), "if"))

    def test_clear_runs_exactly_when_fallback_runs(self):
        self.assertEqual(value(step("clear_execution_file"), "if"), value(step("claude_fallback"), "if"))

    def test_review_outputs_come_from_usage_step(self):
        outputs = mapping(job("review"), "outputs")
        for key in USAGE_KEYS:
            with self.subTest(key=key):
                self.assertEqual(outputs[key], f"${{{{ steps.usage.outputs.{key} }}}}")

    def test_post_receives_usage_and_expected_results(self):
        env = mapping(job("post"), "env")
        for key in USAGE_KEYS:
            with self.subTest(key=key):
                self.assertEqual(env[f"PR_REVIEW_{key.upper()}"], f"${{{{ needs.review.outputs.{key} }}}}")
        self.assertEqual(env["PR_REVIEW_MAX_TURNS"], "${{ env.REVIEW_MAX_TURNS }}")
        for _, variable, _ in pr_review.USAGE_VARIABLES:
            with self.subTest(variable=variable):
                self.assertIn(variable, env)
        self.assertEqual(env["PR_REVIEW_EXPECTED"], "bug")

    def test_run_has_no_expression(self):
        self.assertEqual([(number, line) for number, line in run_lines() if "${{" in line], [])


if __name__ == "__main__":
    unittest.main()
