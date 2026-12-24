"""2단 검토 워크플로의 main 커밋을 정하고 꺼내는 step, 입력을 모아 넘기는 step, stage step, 보안 리뷰 job, 확인 job, job 사이의 값 연결을 검사한다.
스크립트의 stage 명령이 내는 결과 스키마와 시스템 프롬프트, usage 명령이 내는 측정 값, 명령마다 필요한 인자만 받는지도 본다.

워크플로는 workflow_steps로 읽는다. step은 job과 id로 찾고, run의 글은 GitHub처럼 셸에 넘겨 실행한다. if와 표현식은 값을 넣어 계산한다.
"""

from __future__ import annotations

import contextlib
import io
import itertools
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import unittest
from dataclasses import dataclass
from pathlib import Path
from unittest import mock

import pr_review
import workflow_steps
from helpers import SCRIPTS_DIR
from test_pr_review import FakeGh
from workflow_steps import block, children, indent, key_line, mapping, run_lines, value

ROOT = SCRIPTS_DIR.parent.parent
WORKFLOW = (ROOT / ".github" / "workflows" / "pr-review.yml").read_text(encoding="utf-8").split("\n")
COMMON = (ROOT / ".agents" / "pr-review-common.md").read_text(encoding="utf-8")
EXECUTION_FILE = "claude-execution-output.json"
USAGE_KEYS = ("model", "turns", "subtype", "cost")
# if와 ${{ }} 안의 글을 이루는 조각. 여기 없는 문법을 쓴 표현식은 계산하지 못하고 실패한다
EXPRESSION_PART = re.compile(
    r"\s*(?:(?P<operator>&&|\|\||==|!=|[()])|(?P<text>'[^']*')|(?P<status>!?(?:always|success|cancelled)\(\))|(?P<name>[A-Za-z_][\w.-]*)(?![\w.(-]))"
)
OPERATORS = {"&&": "and", "||": "or"}
RESULTS = ("success", "failure", "skipped", "cancelled")
REVIEWERS = ("review", "security")
MODEL_JOBS = (*REVIEWERS, "confirm")
# bash step을 실행하는 명령. GitHub이 shell: bash로 적은 step을 실행하는 명령과 같다
BASH = ["bash", "--noprofile", "--norc", "-eo", "pipefail"]


# pr_review.py가 import하는 모듈
MODULES = {f"scripts/harness/{name}": (SCRIPTS_DIR / name).read_text(encoding="utf-8") for name in ("check_docs.py", "_utils.py")}


def job(name: str) -> list[str]:
    return workflow_steps.job(WORKFLOW, name)


def step(step_id: str, job_name: str = "review") -> list[str]:
    return workflow_steps.step(job(job_name), step_id)


def steps(job_name: str) -> list[list[str]]:
    lines = job(job_name)
    return [[line, *children(lines, number)] for number, line in enumerate(lines) if line.startswith("      - ")]


def run_text(lines: list[str]) -> str:
    """step의 run. 한 줄짜리와 블록 모두다."""
    run = value(lines, "run")
    return block(lines, "run") if run == "|" else run


def field(lines: list[str], key: str) -> str:
    """job이나 step 자신의 key 값. 없으면 빈 글이다. 그 안의 step이나 run에 든 줄은 보지 않는다."""
    own = [line.strip().removeprefix("- ") for number, line in enumerate(lines) if number == 0 or indent(line) == indent(lines[0]) + 2]
    return next((line.removeprefix(f"{key}: ") for line in own if line.startswith(f"{key}: ")), "")


def evaluate(expression: str, context: dict[str, str], succeeded: bool = True, cancelled: bool = False) -> object:
    """GitHub 표현식의 값. context에 없는 이름은 GitHub처럼 빈 글이다. succeeded와 cancelled는 success()와 cancelled()의 값이다."""
    statuses = {"always()": True, "success()": succeeded, "cancelled()": cancelled}
    parts, at = [], 0
    while at < len(expression.rstrip()):
        part = EXPRESSION_PART.match(expression, at)
        if not part:
            raise AssertionError(f"계산하지 못하는 표현식: {expression}")
        at = part.end()
        if part["operator"]:
            parts.append(OPERATORS.get(part["operator"], part["operator"]))
        elif part["status"]:
            parts.append(str(statuses[part["status"].removeprefix("!")] != part["status"].startswith("!")))
        else:
            parts.append(part["text"] or repr(context.get(part["name"], "")))
    return eval(" ".join(parts), {"__builtins__": {}})


def runs(lines: list[str], context: dict[str, str], succeeded: bool = True, cancelled: bool = False) -> bool:
    """job이나 step이 도는가. succeeded는 앞의 것이 모두 성공했는가, cancelled는 실행이 취소됐는가다. if에 상태 함수가 없으면 GitHub처럼 success()를 붙인다."""
    condition = field(lines, "if") or "success()"
    if not re.search(r"\b(?:always|success|failure|cancelled)\(", condition):
        condition = f"success() && ({condition})"
    return bool(evaluate(condition, context, succeeded and not cancelled, cancelled))


def job_runs(
    name: str, results: dict[str, str], outputs: dict[str, str] | None = None, source: str = "o/r", cancelled: bool = False,
) -> bool:
    """앞 job의 결과가 results이고 output이 outputs(예: `prepare.outputs.skip`)일 때 job이 도는가.

    source는 PR 브랜치의 저장소이고, cancelled는 실행이 취소됐는가다.
    """
    needed = re.findall(r"\w+", field(job(name), "needs"))
    repository = {"github.repository": "o/r", "github.event.pull_request.head.repo.full_name": source}
    context = {**repository, **{f"needs.{key}.result": results[key] for key in needed}, **under("needs", outputs or {})}
    return runs(job(name), context, all(results[key] == "success" for key in needed), cancelled)


def filled(values: dict[str, str], context: dict[str, str]) -> dict[str, str]:
    """env나 outputs의 표현식을 값으로 바꾼 것."""
    return {
        name: re.sub(r"\$\{\{\s*(.*?)\s*\}\}", lambda found: str(evaluate(found[1], context)), text) for name, text in values.items()
    }


def under(prefix: str, values: dict[str, str]) -> dict[str, str]:
    return {f"{prefix}.{name}": text for name, text in values.items()}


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


class StepRunner(unittest.TestCase):
    """step의 run 블록을 GitHub처럼 실행한다. RUNNER_TEMP와 GITHUB_OUTPUT은 임시 경로다."""

    def setUp(self):
        self.temp = Path(tempfile.mkdtemp(prefix="pr-review-workflow-"))
        self.runner_temp = self.temp / "runner"
        self.runner_temp.mkdir()
        self.output = self.temp / "output"
        self.output.write_text("")
        self.addCleanup(shutil.rmtree, self.temp, ignore_errors=True)

    def run_step(self, lines: list[str], env: dict | None = None, cwd: Path | None = None) -> subprocess.CompletedProcess:
        script = self.temp / "step.script"
        script.write_text(run_text(lines), encoding="utf-8")
        merged = {
            "PATH": os.environ["PATH"],
            "RUNNER_TEMP": str(self.runner_temp),
            "GITHUB_OUTPUT": str(self.output),
            **(env or {}),
        }
        return subprocess.run([*BASH, str(script)], capture_output=True, text=True, env=merged, cwd=cwd or self.temp)


class ClearExecutionFileTests(StepRunner):
    """대체 모델 앞에서 기본 모델의 실행 기록을 지운다."""

    def test_removes_the_record(self):
        record = self.runner_temp / EXECUTION_FILE
        record.write_text("[]")
        done = self.run_step(step("clear_execution_file"))
        self.assertEqual(done.returncode, 0, done.stderr)
        self.assertFalse(record.exists())

    def test_succeeds_without_the_record(self):
        done = self.run_step(step("clear_execution_file"))
        self.assertEqual(done.returncode, 0, done.stderr)


class UsageCommandTests(StepRunner):
    """usage 명령이 실행 기록과 모델 단계의 outcome으로 측정 값을 GITHUB_OUTPUT에 쓴다."""

    def check(self, written: str, record: str | None = "[]", claude: str = "success", fallback: str = "skipped") -> None:
        if record is not None:
            (self.runner_temp / EXECUTION_FILE).write_text(record, encoding="utf-8")
        env = {"CLAUDE_OUTCOME": claude, "FALLBACK_OUTCOME": fallback, "REVIEW_MODEL": "primary-model", "REVIEW_FALLBACK_MODEL": "fallback-model"}
        runner = {"PATH": os.environ["PATH"], "RUNNER_TEMP": str(self.runner_temp), "GITHUB_OUTPUT": str(self.output)}
        self.output.write_text("")
        done = subprocess.run([sys.executable, str(SCRIPTS_DIR / "pr_review.py"), "usage"], env={**runner, **env}, capture_output=True, text=True)
        self.assertEqual((done.returncode, done.stderr), (0, ""))
        self.assertEqual(self.output.read_text(encoding="utf-8"), written)

    def test_values_come_from_the_last_result(self):
        first = {"type": "result", "subtype": "error_during_execution", "num_turns": 1, "total_cost_usd": 0.01}
        last = {"type": "result", "subtype": "success", "num_turns": 12, "total_cost_usd": 0.5123}
        for messages in (
            [first, last, {"type": "assistant", "num_turns": 99}, "글"],
            [{"type": "system", "subtype": "init"}, first, {"type": "assistant", "message": {}}, last],
        ):
            with self.subTest(messages=messages):
                self.check("model=primary-model\nturns=12\nsubtype=success\ncost=0.5123\n", json.dumps(messages))

    def test_record_that_is_missing_or_cannot_be_read_leaves_only_the_model(self):
        for record in (None, "", "{", "{}", "null", "[]", '[{"type": "assistant"}]'):
            with self.subTest(record=record):
                self.check("model=primary-model\nturns=\nsubtype=\ncost=\n", record)

    def test_fallback_model_without_a_record(self):
        self.check("model=fallback-model\nturns=\nsubtype=\ncost=\n", None, claude="success", fallback="failure")

    def test_model_is_the_one_whose_step_ran_last(self):
        models = {
            ("success", "skipped"): "primary-model",
            ("failure", "skipped"): "primary-model",
            ("cancelled", "skipped"): "primary-model",
            ("success", "success"): "fallback-model",
            ("failure", "success"): "fallback-model",
            ("failure", "failure"): "fallback-model",
            ("skipped", "skipped"): "",
        }
        for (claude, fallback), model in models.items():
            with self.subTest(claude=claude, fallback=fallback):
                self.check(f"model={model}\nturns=\nsubtype=\ncost=\n", claude=claude, fallback=fallback)

    def test_value_outside_the_format_is_empty_and_does_not_add_an_output(self):
        for result in (
            {"subtype": "success\nmodel=other", "num_turns": "3\n", "total_cost_usd": "1\ncost=2"},
            {"subtype": "success\nturns=99", "num_turns": "1=2", "total_cost_usd": "1 2"},
        ):
            with self.subTest(result=result):
                self.check("model=primary-model\nturns=\nsubtype=\ncost=\n", json.dumps([{"type": "result", **result}]))

    def test_cost_has_four_decimals_or_is_empty(self):
        # 키는 실행 기록에 적히는 JSON 글이다
        costs = {
            "1.1494840000000002": "1.1495", "5e-05": "0.0001", "4e-05": "0.0000", "1.2e-03": "0.0012", "3": "3.0000",
            "true": "", "NaN": "", "Infinity": "", "null": "", '"0.5"': "", "1" + "0" * 400: "",
        }
        for raw, cost in costs.items():
            with self.subTest(raw=raw[:20]):
                self.check(f"model=primary-model\nturns=\nsubtype=\ncost={cost}\n", f'[{{"type": "result", "total_cost_usd": {raw}}}]')


class WiringTests(unittest.TestCase):
    """step의 조건과 job 사이의 값 연결."""

    def test_usage_runs_after_failures(self):
        for job_name in MODEL_JOBS:
            with self.subTest(job=job_name):
                self.assertTrue(runs(step("usage", job_name), {}, succeeded=False))

    def test_clear_runs_exactly_when_fallback_runs(self):
        self.assertEqual(value(step("clear_execution_file"), "if"), value(step("claude_fallback"), "if"))

    def test_review_outputs_come_from_usage_step(self):
        outputs = mapping(job("review"), "outputs")
        for key in USAGE_KEYS:
            with self.subTest(key=key):
                self.assertEqual(outputs[key], f"${{{{ steps.usage.outputs.{key} }}}}")

    def test_usage_step_passes_the_outcomes_of_its_own_job(self):
        for job_name in MODEL_JOBS:
            with self.subTest(job=job_name):
                usage = step("usage", job_name)
                self.assertEqual(run_text(usage), 'python3 "$RUNNER_TEMP/review-main/scripts/harness/pr_review.py" usage')
                self.assertEqual(mapping(usage, "env"), {
                    "CLAUDE_OUTCOME": "${{ steps.claude.outcome }}", "FALLBACK_OUTCOME": "${{ steps.claude_fallback.outcome }}",
                })
                for step_id in ("claude", "claude_fallback"):
                    self.assertTrue(step(step_id, job_name))

    def test_post_receives_usage_and_expected_results(self):
        env = mapping(job("post"), "env")
        for key in USAGE_KEYS:
            with self.subTest(key=key):
                self.assertEqual(env[f"PR_REVIEW_{key.upper()}"], f"${{{{ needs.review.outputs.{key} }}}}")
        self.assertEqual(env["PR_REVIEW_MAX_TURNS"], "${{ env.REVIEW_MAX_TURNS }}")
        self.assertEqual(env["PR_REVIEW_EXPECTED"], "bug,security,confirm")

    def test_condition_without_a_status_function_needs_success(self):
        for condition, after_failure in {"": False, "a == ''": False, "success() || a == ''": True, "always() && a == ''": True}.items():
            with self.subTest(condition=condition):
                lines = ["      - name: 단계", *([f"        if: {condition}"] if condition else [])]
                self.assertTrue(runs(lines, {}))
                self.assertEqual(runs(lines, {}, succeeded=False), after_failure)
        with self.assertRaises(AssertionError):
            evaluate("failure() && a == ''", {})

    def test_status_functions_after_a_failure_and_in_a_cancelled_run(self):
        expected = {"": (False, False), "a == ''": (False, False), "always()": (True, True), "a == '' && !cancelled()": (True, False), "cancelled()": (False, True)}
        for condition, (after_failure, when_cancelled) in expected.items():
            with self.subTest(condition=condition):
                lines = ["      - name: 단계", *([f"        if: {condition}"] if condition else [])]
                self.assertEqual(runs(lines, {}, succeeded=False), after_failure)
                self.assertEqual(runs(lines, {}, cancelled=True), when_cancelled)

    def test_run_has_no_expression(self):
        self.assertEqual([(number, line) for number, line in run_lines(WORKFLOW) if "${{" in line], [])


def git_env(home: Path) -> dict[str, str]:
    """기기의 git 설정(서명, 훅, 기본 브랜치)이 끼어들지 않는 환경."""
    return {
        "PATH": os.environ["PATH"],
        "HOME": str(home),
        "GIT_CONFIG_NOSYSTEM": "1",
        "GIT_CONFIG_GLOBAL": os.devnull,
        "GIT_AUTHOR_NAME": "t",
        "GIT_AUTHOR_EMAIL": "t@example.com",
        "GIT_COMMITTER_NAME": "t",
        "GIT_COMMITTER_EMAIL": "t@example.com",
    }


def git(cwd: Path, *args: str) -> str:
    done = subprocess.run(["git", *args], cwd=cwd, env=git_env(cwd), capture_output=True, text=True, check=True)
    return done.stdout.strip()


def commit_files(repo: Path, files: dict[str, str | None], message: str) -> str:
    """files의 경로를 쓰거나(None이면 지우고) 커밋한다. 커밋의 SHA를 돌려준다."""
    for path, text in files.items():
        target = repo / path
        if text is None:
            target.unlink()
        else:
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(text, encoding="utf-8")
    git(repo, "add", "-A")
    git(repo, "commit", "-q", "-m", message)
    return git(repo, "rev-parse", "HEAD")


class MainShaStepTests(StepRunner):
    """첫 job이 main 커밋의 40자 SHA만 output으로 낸다."""

    def repository(self, *init: str) -> Path:
        repo = self.temp / "main"
        repo.mkdir()
        git(repo, "init", "-q", *init)
        commit_files(repo, {"REVIEW.md": "규칙\n"}, "main")
        return repo

    def main_sha(self, repo: Path) -> subprocess.CompletedProcess:
        return self.run_step(step("main_sha", "prepare"), git_env(self.temp), cwd=repo)

    def test_writes_the_head_sha(self):
        repo = self.repository()
        done = self.main_sha(repo)
        self.assertEqual(done.returncode, 0, done.stderr)
        self.assertEqual(self.output.read_text(encoding="utf-8"), f"sha={git(repo, 'rev-parse', 'HEAD')}\n")

    def test_fails_without_output_when_head_is_not_a_40_character_sha(self):
        repo = self.repository("--object-format=sha256")
        self.assertEqual(len(git(repo, "rev-parse", "HEAD")), 64)
        done = self.main_sha(repo)
        self.assertNotEqual(done.returncode, 0)
        self.assertEqual(self.output.read_text(encoding="utf-8"), "")


class PickedCommitRunner(StepRunner):
    """첫 job이 정한 커밋이 있는 원격 저장소와 PR head를 받은 작업 트리. 지침, REVIEW.md, 스크립트가 정한 커밋, main 끝, PR head에서 다르다."""

    PICKED = {
        ".agents/pr-review-common.md": "공통 지침 main\n",
        ".agents/skills/pr-review/SKILL.md": "스킬 main\n",
        "REVIEW.md": "루트 규칙 main\n",
        "scripts/harness/pr_review.py": "print('main')\n",
        **MODULES,
        "docs/other.md": "꺼내지 않는 문서\n",
    }

    def setUp(self):
        super().setUp()
        source = self.temp / "source"
        source.mkdir()
        git(source, "init", "-q", "-b", "main")
        self.picked = commit_files(source, self.PICKED, "정한 커밋")
        # main 끝은 정한 커밋보다 뒤다. 그 뒤 커밋은 지침, REVIEW.md, 스크립트가 다르다.
        self.without_review = commit_files(source, {"REVIEW.md": None}, "REVIEW.md 없음")
        commit_files(source, {
            "REVIEW.md": "루트 규칙 나중\n",
            ".agents/pr-review-common.md": "공통 지침 나중\n",
            "scripts/harness/pr_review.py": "print('나중')\n",
        }, "나중 커밋")
        origin = self.temp / "origin.git"
        git(self.temp, "clone", "-q", "--bare", str(source), str(origin))
        # PR head를 받은 작업 트리. 같은 경로에 PR이 고친 판이 있다.
        self.work = self.temp / "work"
        self.work.mkdir()
        git(self.work, "init", "-q", "-b", "pr")
        commit_files(self.work, {
            ".agents/pr-review-common.md": "공통 지침 PR\n",
            "REVIEW.md": "루트 규칙 PR\n",
            "scripts/harness/pr_review.py": "print('PR')\n",
        }, "PR head")
        git(self.work, "remote", "add", "origin", origin.as_uri())
        self.source = source

    def extract(self, sha: str) -> subprocess.CompletedProcess:
        return self.run_step(step("extract"), {**git_env(self.temp), "REVIEW_SHA": sha}, cwd=self.work)


class ExtractStepTests(PickedCommitRunner):
    """review job이 첫 job이 정한 커밋에서 지침과 스크립트를 꺼낸다. PR head와 main 끝의 판은 쓰지 않는다."""

    def test_extracts_only_directories_from_the_picked_commit(self):
        done = self.extract(self.picked)
        self.assertEqual(done.returncode, 0, done.stderr)
        root = self.runner_temp / "review-main"
        expected = git(self.source, "ls-tree", "-r", "--name-only", self.picked, ".agents", "scripts/harness").splitlines()
        extracted = sorted(str(path.relative_to(root)) for path in root.rglob("*") if path.is_file())
        self.assertEqual(extracted, sorted(expected))
        for path in expected:
            with self.subTest(path=path):
                self.assertEqual((root / path).read_text(encoding="utf-8"), self.PICKED[path])
        self.assertEqual([path.name for path in self.runner_temp.iterdir()], ["review-main"])


class StageSchemaTests(unittest.TestCase):
    """stage가 내는 결과 스키마가 지침의 "결과" 절과 같고, 작은따옴표 안에 한 줄로 들어간다."""

    def test_fields_match_the_result_table(self):
        schema = pr_review.STAGES["bug"].schema
        table = result_table()
        self.assertEqual(set(schema["properties"]), set(table))
        for name in ("findings", "previous", "pre_existing", "questions"):
            with self.subTest(field=name):
                self.assertEqual(set(schema["properties"][name]["items"]["properties"]), set(table[name]))

    def test_required_fields(self):
        schema = pr_review.STAGES["bug"].schema
        table = result_table()
        self.assertEqual(set(schema["required"]), set(table))
        for name in ("findings", "pre_existing", "questions"):
            with self.subTest(field=name):
                self.assertEqual(set(schema["properties"][name]["items"]["required"]), set(table[name]))
        self.assertEqual(set(schema["properties"]["previous"]["items"]["required"]), {"id", "status"})

    def test_filled_result_shows_rule_and_pre_existing_in_summary(self):
        result = sample(pr_review.STAGES["bug"].schema)
        review = pr_review.build_review(result, None, "a" * 40, {"src/A.kt"})
        summary = pr_review.render_summary(review)
        self.assertIn("- [P0] R1-1 `src/A.kt:3` · 인라인 없음\n  - title 값\n  - 조건: when 값\n  - 원인: why 값\n  - 규칙: rule 값\n", summary)
        self.assertEqual(pr_review.parse_state(summary)["findings"][0]["kind"], "kind 값")
        self.assertIn("#### 원래 있던 결함\n- `src/A.kt:3`\n  - title 값\n  - 조건: when 값\n", summary)

    def test_line_fits_in_single_quotes_and_reads_back(self):
        quoted = {"type": "string", "enum": ["it's", "\\'", "줄\n바꿈\u2028"]}
        for schema in (pr_review.STAGES["bug"].schema, quoted):
            with self.subTest(schema=schema):
                line = pr_review.schema_line(schema)
                self.assertTrue(line.isascii())
                self.assertEqual(line.splitlines(), [line])
                self.assertNotIn("'", line)
                self.assertEqual(json.loads(line), schema)


class StageRunner(StepRunner):
    """임시 저장소에서 stage 명령을 실행한다. self.input은 collect가 쓴 디렉터리 자리다."""

    def setUp(self):
        super().setUp()
        self.input = self.temp / "input"
        self.input.mkdir()
        self.write_changed()
        self.out = self.temp / "system.md"

    def write_changed(self, *paths: str) -> None:
        (self.input / "changed-paths.json").write_text(json.dumps(paths), encoding="utf-8")

    def run_stage(self, repo: Path, ref: str, github_output: bool = True, **changed: str) -> subprocess.CompletedProcess:
        """changed에 적은 인자만 바꾼다."""
        values = {"name": "bug", "ref": ref, "input": str(self.input), "out": str(self.out), **changed}
        args = [part for key, text in values.items() for part in (f"--{key}", text)]
        env = {**git_env(self.temp), **({"GITHUB_OUTPUT": str(self.output)} if github_output else {})}
        command = [sys.executable, str(SCRIPTS_DIR / "pr_review.py"), "stage", *args]
        return subprocess.run(command, cwd=repo, env=env, capture_output=True, text=True)

    def assert_fails_without_output(self, done: subprocess.CompletedProcess) -> None:
        """schema와 omitted를 모두 쓰지 않는다."""
        self.assertNotEqual(done.returncode, 0)
        self.assertNotIn("Traceback", done.stderr)
        self.assertEqual(self.output.read_text(encoding="utf-8"), "")
        self.assertEqual(done.stdout, "")


class StageCommandTests(StageRunner, PickedCommitRunner):
    """stage 명령이 --ref 커밋의 파일로 시스템 프롬프트를 쓰고, 다 쓴 뒤에만 omitted와 schema를 낸다."""

    # 줄바꿈을 바꾸거나 더하면 바이트가 달라지는 글
    PICKED = {
        **PickedCommitRunner.PICKED,
        ".agents/pr-review-common.md": "공통 지침 main\r\n끝에 줄바꿈 없음",
        "REVIEW.md": "\n루트 규칙 main\r\n\n",
    }

    def stage(self, ref: str = "", **changed) -> subprocess.CompletedProcess:
        """ref를 적지 않으면 정한 커밋으로 부른다."""
        return self.run_stage(self.source, ref or self.picked, **changed)

    def test_reads_the_ref_and_not_the_working_tree(self):
        (self.source / "REVIEW.md").write_text("커밋하지 않은 규칙\n", encoding="utf-8")
        done = self.stage()
        self.assertEqual(done.returncode, 0, done.stderr)
        expected = self.PICKED[".agents/pr-review-common.md"] + "\n\n" + self.PICKED["REVIEW.md"]
        self.assertEqual(self.out.read_bytes(), expected.encode("utf-8"))

    def test_omitted_and_schema_go_to_github_output_or_stdout(self):
        lines = f"omitted=[]\nschema={pr_review.schema_line(pr_review.STAGES['bug'].schema)}\n"
        self.assertEqual(self.stage().stdout, "")
        self.assertEqual(self.output.read_text(encoding="utf-8"), lines)
        self.assertEqual(self.stage(github_output=False).stdout, lines)

    def test_fails_without_output_when_the_commit_has_no_review_md(self):
        self.assert_fails_without_output(self.stage(ref=self.without_review))
        self.assertFalse(self.out.exists())

    def test_fails_without_output_when_ref_is_not_a_40_character_sha(self):
        for ref in ("main", self.picked[:12], self.picked + "\n", "A" * 40):
            with self.subTest(ref=ref):
                self.assert_fails_without_output(self.stage(ref=ref))

    def test_fails_without_output_when_input_is_missing(self):
        self.assert_fails_without_output(self.stage(input=str(self.temp / "없음")))

    def test_fails_without_output_when_the_stage_is_unknown(self):
        self.assert_fails_without_output(self.stage(name="style"))

    def test_fails_without_output_when_out_cannot_be_written(self):
        self.assert_fails_without_output(self.stage(out=str(self.temp / "없음" / "system.md")))


class StageDirectoryReviewTests(StageRunner):
    """stage가 바뀐 파일의 상위 디렉터리에 있는 REVIEW.md를 --ref 커밋에서 읽어 시스템 프롬프트의 끝에 붙인다."""

    COMMON = "공통 지침\n"
    ROOT_REVIEW = "루트 규칙\n"
    # 디렉터리마다 있는 REVIEW.md의 글
    REVIEWS = {"notification-core": "core 규칙\n", "notification-worker": "worker 규칙\n"}

    def setUp(self):
        super().setUp()
        self.repo = self.temp / "repo"
        self.repo.mkdir()
        git(self.repo, "init", "-q", "-b", "main")
        self.main = self.commit({".agents/pr-review-common.md": self.COMMON, "REVIEW.md": self.ROOT_REVIEW}, self.REVIEWS)

    def commit(self, files: dict[str, str | None], reviews: dict[str, str] | None = None) -> str:
        """files와, reviews의 디렉터리마다 REVIEW.md를 커밋한다."""
        written = {f"{directory}/REVIEW.md": text for directory, text in (reviews or {}).items()}
        return commit_files(self.repo, {**files, **written}, "커밋")

    def stage(self, *changed: str, ref: str = "") -> str:
        """바뀐 경로로 stage를 부르고, 루트 REVIEW.md 뒤에 붙은 글을 돌려준다."""
        self.write_changed(*changed)
        return self.appended(ref or self.main)

    def appended(self, ref: str, root_review: str = ROOT_REVIEW) -> str:
        self.output.write_text("")
        done = self.run_stage(self.repo, ref)
        self.assertEqual(done.returncode, 0, done.stderr)
        prompt = self.out.read_bytes().decode("utf-8")
        head = f"{self.COMMON}\n\n{root_review}"
        self.assertTrue(prompt.startswith(head), prompt[:200])
        return prompt[len(head):]

    def omitted(self) -> list[str]:
        lines = self.output.read_text(encoding="utf-8").splitlines()
        self.assertEqual([line.split("=", 1)[0] for line in lines], ["omitted", "schema"])
        return json.loads(lines[0].removeprefix("omitted="))

    @staticmethod
    def attached(*reviews: tuple[str, str]) -> str:
        """제목 줄에 적힌 경로와 글로 만든, 시스템 프롬프트에 붙을 글."""
        return "".join(f"\n\n# {path}\n\n{text}" for path, text in reviews)

    def test_only_reviews_above_the_changed_file_are_attached(self):
        core = self.attached(("notification-core/REVIEW.md", "core 규칙\n"))
        self.assertEqual(self.stage("notification-core/src/X.kt"), core)
        self.assertEqual(self.omitted(), [])
        self.assertEqual(self.stage("notification-core-2/src/X.kt", "README.md"), "")

    def test_reviews_come_from_the_ref_and_not_from_the_pr_head(self):
        self.commit({}, {"notification-core": "core 규칙 PR\n", "ai-service": "PR에만 있는 규칙\n"})
        self.assertEqual(
            self.stage("notification-core/REVIEW.md", "ai-service/REVIEW.md", "ai-service/src/X.kt"),
            self.attached(("notification-core/REVIEW.md", "core 규칙\n")),
        )

    def test_deleted_file_and_old_path_of_a_renamed_file_count(self):
        reviews = {"deleted": "지운 쪽\n", "old": "앞 경로\n", "new": "뒤 경로\n"}
        base = self.commit({"deleted/A.kt": "a\n" * 9, "old/B.kt": "b\n" * 9}, reviews)
        head = self.commit({"deleted/A.kt": None, "old/B.kt": None, "new/B.kt": "b\n" * 9})
        patch = pr_review.Patch.parse(git(self.repo, "diff", "-M", base, head) + "\n")
        self.assertIn(("old/B.kt", "new/B.kt"), [(file.old_path, file.new_path) for file in patch.files])
        pr_review.write_input(self.input, {"user": {"login": "w"}}, [], None, patch, pr_review.Patch())
        expected = self.attached(*((f"{directory}/REVIEW.md", reviews[directory]) for directory in ("deleted", "new", "old")))
        self.assertEqual(self.appended(base), expected)

    def test_shallow_directory_comes_first_and_every_file_once(self):
        ref = self.commit({}, {"a/b/c": "깊은 규칙\n", "b": "b 규칙\n", "z": "z 규칙\n", "a/b": "중간 규칙\n"})
        self.assertEqual(
            self.stage("a/b/c/X.kt", "a/b/c/Y.kt", "a/b/Z.kt", "z/X.kt", "b/X.kt", "REVIEW.md", ref=ref),
            self.attached(
                ("b/REVIEW.md", "b 규칙\n"), ("z/REVIEW.md", "z 규칙\n"), ("a/b/REVIEW.md", "중간 규칙\n"), ("a/b/c/REVIEW.md", "깊은 규칙\n"),
            ),
        )

    def test_file_over_the_limit_is_left_out_whole_and_the_next_one_is_tried(self):
        # 합은 바이트로 센다. 셋째 파일까지의 합이 상한과 같다
        fits, over, last = "가" * 33_333 + "x", "나" * 16_667, "c" * 50_000
        self.assertEqual(len((fits + last).encode()), pr_review.DIRECTORY_REVIEW_LIMIT)
        root = "r" * (pr_review.DIRECTORY_REVIEW_LIMIT + 1)
        ref = self.commit({"REVIEW.md": root}, {"a": fits, "b": over, "c": last, "d": "d"})
        self.write_changed("a/X.kt", "b/X.kt", "c/X.kt", "d/X.kt")
        self.assertEqual(self.appended(ref, root), self.attached(("a/REVIEW.md", fits), ("c/REVIEW.md", last)))
        self.assertEqual(self.omitted(), ["b/REVIEW.md", "d/REVIEW.md"])

    def test_directory_names_with_hangul_space_or_newline_are_attached(self):
        names = {"한글 모듈": "한글 모듈/REVIEW.md", "빈 칸": "빈 칸/REVIEW.md", "줄\n바꿈": '"줄\\n바꿈/REVIEW.md"'}
        ref = self.commit({}, {directory: f"{title}의 규칙\n" for directory, title in names.items()})
        for directory, title in names.items():
            with self.subTest(directory=directory):
                self.assertEqual(self.stage(f"{directory}/X.kt", ref=ref), self.attached((title, f"{title}의 규칙\n")))
        large = self.commit({}, dict.fromkeys(names, "x" * (pr_review.DIRECTORY_REVIEW_LIMIT + 1)))
        self.assertEqual(self.stage(*(f"{directory}/X.kt" for directory in names), ref=large), "")
        self.assertEqual(self.omitted(), sorted(f"{directory}/REVIEW.md" for directory in names))

    def test_fails_without_output_when_the_path_list_is_missing_or_malformed(self):
        listed = self.input / "changed-paths.json"
        for raw in (b"", b"{", b"{}", b'"a/X.kt"', b"null", b'["a/X.kt", 1]', b"\xff"):
            with self.subTest(raw=raw):
                listed.write_bytes(raw)
                self.assert_fails_without_output(self.run_stage(self.repo, self.main))
        listed.unlink()
        self.assert_fails_without_output(self.run_stage(self.repo, self.main))

    def remove_object(self, name: str) -> None:
        """커밋에는 적혀 있지만 읽을 수 없는 파일이나 디렉터리로 만든다."""
        sha = git(self.repo, "rev-parse", f"{self.main}:{name}")
        (self.repo / ".git" / "objects" / sha[:2] / sha[2:]).unlink()

    def test_fails_without_output_when_a_listed_review_cannot_be_read(self):
        self.remove_object("notification-core/REVIEW.md")
        self.write_changed("notification-core/src/X.kt")
        done = self.run_stage(self.repo, self.main)
        self.assert_fails_without_output(done)
        self.assertIn("notification-core/REVIEW.md", done.stderr)

    def test_fails_without_output_when_the_files_of_the_ref_cannot_be_listed(self):
        self.remove_object("notification-worker")
        done = self.run_stage(self.repo, self.main)
        self.assert_fails_without_output(done)
        self.assertIn("ls-tree", done.stderr)


class ConfirmStageTests(StageRunner):
    """stage --name confirm이 공통 지침, 루트 REVIEW.md, 확인 지침, 하위 REVIEW.md의 순서로 잇고 확인 결과의 스키마를 낸다."""

    def test_prompt_order_and_schema(self):
        repo = self.temp / "repo"
        repo.mkdir()
        git(repo, "init", "-q", "-b", "main")
        ref = commit_files(repo, {
            ".agents/pr-review-common.md": "공통 지침", "REVIEW.md": "루트 규칙", ".agents/pr-review-confirm.md": "확인 지침", "core/REVIEW.md": "core 규칙",
        }, "main")
        self.write_changed("core/src/X.kt")
        done = self.run_stage(repo, ref, name="confirm")
        self.assertEqual(done.returncode, 0, done.stderr)
        self.assertEqual(self.out.read_text(encoding="utf-8"), "공통 지침\n\n루트 규칙\n\n확인 지침\n\n# core/REVIEW.md\n\ncore 규칙")
        omitted, schema = self.output.read_text(encoding="utf-8").splitlines()
        self.assertEqual(omitted, "omitted=[]")
        self.assertEqual(json.loads(schema.removeprefix("schema=")), {
            "type": "object",
            "properties": {"decisions": {"type": "array", "items": {
                "type": "object",
                "properties": {
                    "id": {"type": "string"},
                    "decision": {"type": "string", "enum": ["유지", "기각", "근거 없음"]},
                    "note": {"type": "string"},
                    "same_as": {"type": "string"},
                },
                "required": ["id", "decision", "note", "same_as"],
            }}},
            "required": ["decisions"],
        })

    def test_every_prompt_file_is_in_the_repository(self):
        for name, stage in pr_review.STAGES.items():
            for path in stage.prompt_files:
                with self.subTest(stage=name, path=path):
                    self.assertTrue((ROOT / path).is_file())


class SecurityStageTests(StageRunner):
    """stage --name security가 공통 지침, 루트 REVIEW.md, 보안 지침, 하위 REVIEW.md의 순서로 잇고 버그 리뷰와 같은 스키마를 낸다."""

    def test_prompt_order_and_schema(self):
        repo = self.temp / "repo"
        repo.mkdir()
        git(repo, "init", "-q", "-b", "main")
        ref = commit_files(repo, {
            ".agents/pr-review-common.md": "공통 지침", "REVIEW.md": "루트 규칙", ".agents/pr-review-security.md": "보안 지침", "core/REVIEW.md": "core 규칙",
        }, "main")
        self.write_changed("core/src/X.kt")
        done = self.run_stage(repo, ref, name="security")
        self.assertEqual(done.returncode, 0, done.stderr)
        self.assertEqual(self.out.read_text(encoding="utf-8"), "공통 지침\n\n루트 규칙\n\n보안 지침\n\n# core/REVIEW.md\n\ncore 규칙")
        omitted, schema = self.output.read_text(encoding="utf-8").splitlines()
        self.assertEqual(omitted, "omitted=[]")
        self.assertEqual(schema, f"schema={pr_review.schema_line(pr_review.STAGES['bug'].schema)}")


class StageStepTests(PickedCommitRunner):
    """stage step이 정한 커밋의 스크립트로 시스템 프롬프트와 스키마를 만들고, 두 모델 단계와 post가 그 output을 받는다."""

    # 정한 커밋에만 실제 스크립트가 있다. main 끝과 PR head의 스크립트는 stage를 모른다
    PICKED = {
        **PickedCommitRunner.PICKED,
        "scripts/harness/pr_review.py": (SCRIPTS_DIR / "pr_review.py").read_text(encoding="utf-8"),
    }
    MODEL_STEPS = ("claude", "claude_fallback")

    def extract_and_stage(self, sha: str) -> subprocess.CompletedProcess:
        extracted = self.extract(sha)
        self.assertEqual(extracted.returncode, 0, extracted.stderr)
        # prepare가 모은 입력을 푼 디렉터리
        collected = self.work / ".pr-review-input"
        collected.mkdir()
        (collected / "changed-paths.json").write_text("[]", encoding="utf-8")
        return self.run_step(step("stage"), {**git_env(self.temp), "REVIEW_SHA": sha}, cwd=self.work)

    def test_model_steps_take_the_schema_in_single_quotes(self):
        for step_id in self.MODEL_STEPS:
            with self.subTest(step=step_id):
                schemas = [line for line in block(step(step_id), "claude_args").splitlines() if "--json-schema" in line]
                self.assertEqual(schemas, ["--json-schema '${{ steps.stage.outputs.schema }}'"])

    def test_runs_after_the_input_and_before_the_models_on_the_same_condition(self):
        review = job("review")
        lines = [review.index(f"        id: {step_id}") for step_id in ("extract", "clear_input", "input", "stage", *self.MODEL_STEPS)]
        self.assertEqual(lines, sorted(lines))
        self.assertEqual(field(step("stage"), "if"), field(step("claude"), "if"))

    def test_failure_stops_the_model_steps(self):
        self.assertFalse([line for line in step("stage") if "continue-on-error" in line])
        for step_id in self.MODEL_STEPS:
            with self.subTest(step=step_id):
                self.assertTrue(runs(step(step_id), {}))
                self.assertFalse(runs(step(step_id), {}, succeeded=False))

    def test_env_has_only_the_prepared_commit(self):
        self.assertEqual(mapping(step("stage"), "env"), {"REVIEW_SHA": "${{ needs.prepare.outputs.sha }}"})

    def test_makes_the_prompt_and_schema_from_the_picked_commit(self):
        done = self.extract_and_stage(self.picked)
        self.assertEqual(done.returncode, 0, done.stderr)
        prompt = (self.runner_temp / "pr-review-system.md").read_text(encoding="utf-8")
        self.assertEqual(prompt, self.PICKED[".agents/pr-review-common.md"] + "\n\n" + self.PICKED["REVIEW.md"])
        schema = pr_review.schema_line(pr_review.STAGES["bug"].schema)
        self.assertEqual(self.output.read_text(encoding="utf-8"), f"omitted=[]\nschema={schema}\n")

    def test_fails_without_schema_when_the_commit_has_no_review_md(self):
        done = self.extract_and_stage(self.without_review)
        self.assertEqual(done.returncode, 1, done.stderr)
        self.assertIn("REVIEW.md", done.stderr)
        self.assertEqual(self.output.read_text(encoding="utf-8"), "")

    def test_omitted_reaches_post(self):
        self.assertEqual(mapping(job("review"), "outputs")["omitted"], "${{ steps.stage.outputs.omitted }}")
        self.assertEqual(mapping(job("post"), "env")["PR_REVIEW_OMITTED"], "${{ needs.review.outputs.omitted || needs.security.outputs.omitted }}")


FAKE_GH = """#!{python}
import json, sys
path = sys.argv[2]
if "Accept: application/vnd.github.diff" in sys.argv:
    print({diff!r}, end="")
    sys.exit({diff!r} == "")
elif not path.endswith("/comments"):
    print(json.dumps({{"head": {{"sha": {head!r}}}, "user": {{"login": "writer"}}, "title": "제목", "body": "본문"}}))
"""
DIFF = "diff --git a/src/A.kt b/src/A.kt\n--- a/src/A.kt\n+++ b/src/A.kt\n@@ -1 +1 @@\n-a\n+b\n"


def bug_result(*grades: str) -> str:
    finding = {"path": "src/A.kt", "line": 1, "title": "결함", "when": "조건", "why": "원인", "rule": "", "kind": ""}
    return json.dumps({
        "findings": [{**finding, "grade": grade} for grade in grades],
        "pre_existing": [], "previous": [], "questions": [], "reviewed": "diff", "unverified": [],
    })


class ReadNames(dict):
    """읽은 이름을 names에 모으는 환경 변수."""

    def __init__(self, values: dict[str, str]):
        super().__init__(values)
        self.names = set()

    def __getitem__(self, name: str) -> str:
        self.names.add(name)
        return super().__getitem__(name)

    def get(self, name: str, default: str | None = None) -> str | None:
        self.names.add(name)
        return super().get(name, default)


@dataclass
class JobDone:
    """끝난 job. ran은 돈 step의 id다."""

    result: str
    ran: list[str]
    outputs: dict[str, str]


class WorkflowRunner(PickedCommitRunner):
    """post 앞의 job을 적힌 순서와 조건대로 돌린다. 셸 step은 실제로 실행하고, 액션은 하는 일을 흉내 낸다."""

    PICKED = {
        **PickedCommitRunner.PICKED,
        ".agents/pr-review-security.md": "보안 지침 main\n",
        ".agents/pr-review-confirm.md": "확인 지침 main\n",
        "scripts/harness/pr_review.py": (SCRIPTS_DIR / "pr_review.py").read_text(encoding="utf-8"),
    }
    MODEL_STEPS = {"claude": "REVIEW_MODEL", "claude_fallback": "REVIEW_FALLBACK_MODEL"}
    ENV = mapping(WORKFLOW, "env", depth=0)
    ARTIFACT = "4711"

    def setUp(self):
        super().setUp()
        # PR이 입력 폴더에 후보 파일을 커밋해 두었다
        self.head = commit_files(self.work, {".pr-review-input/candidates.json": "PR이 넣은 후보"}, "PR head")
        self.artifact = self.temp / "artifact"

    def run_workflow(
        self, bug: dict[str, str], confirm: dict[str, str] | None = None, *, security: dict[str, str] | None = None,
        pr_head: str = "", diff: str = DIFF, upload_fails: bool = False, keeps_failed_outputs: bool = True, broken: tuple[str, str] = ("", ""),
    ) -> dict[str, JobDone]:
        """bug, security, confirm은 모델 step마다의 답이다. 답이 없는 모델은 실패한 것이다. security를 주지 않으면 지적이 없는 답이다.

        pr_head는 PR의 현재 head다. diff가 비면 GitHub이 diff를 주지 않는다.
        keeps_failed_outputs는 실패한 step이 실패하기 전에 쓴 output이 남는가다. broken은 실패하는 step의 job과 id다.
        """
        self.answers = {"review": bug, "security": {"claude": bug_result()} if security is None else security, "confirm": confirm or {}}
        self.upload_fails, self.keeps_failed_outputs, self.broken = upload_fails, keeps_failed_outputs, broken
        self.write_gh(diff, pr_head or self.head)
        shutil.rmtree(self.artifact, ignore_errors=True)
        done = {}
        for name in ("prepare", *MODEL_JOBS):
            context = self.needs(done)
            needed = re.findall(r"\w+", field(job(name), "needs"))
            if runs(job(name), context, all(done[key].result == "success" for key in needed)):
                done[name] = self.run_job(name, context)
            else:
                done[name] = JobDone("skipped", [], {})
        return done

    def write_gh(self, diff: str, head: str) -> None:
        gh = self.temp / "bin" / "gh"
        gh.parent.mkdir(exist_ok=True)
        gh.write_text(FAKE_GH.format(python=sys.executable, diff=diff, head=head), encoding="utf-8")
        gh.chmod(0o755)

    def needs(self, done: dict[str, JobDone]) -> dict[str, str]:
        """뒤 job의 표현식이 보는 값."""
        context = {
            "github.repository": "o/r", "github.event.pull_request.head.repo.full_name": "o/r", "github.run_attempt": "2",
            "github.event.pull_request.number": "7", "github.event.pull_request.head.sha": self.head, **under("env", self.ENV),
        }
        for name, finished in done.items():
            context |= {f"needs.{name}.result": finished.result, **under(f"needs.{name}.outputs", finished.outputs)}
        return context

    def post_runs(self, done: dict[str, JobDone]) -> bool:
        results = {name: finished.result for name, finished in done.items()}
        return job_runs("post", results, {f"{name}.outputs.{key}": text for name, one in done.items() for key, text in one.outputs.items()})

    def post_env(self, done: dict[str, JobDone]) -> dict[str, str]:
        return filled(mapping(job("post"), "env"), self.needs(done))

    def candidates(self) -> list[dict]:
        """confirm job이 받은 후보."""
        written = self.temp / "workspace-confirm" / ".pr-review-input" / "candidates.json"
        return json.loads(written.read_text(encoding="utf-8"))

    def workspace(self, name: str) -> Path:
        """checkout step이 받은 작업 트리. prepare는 main의 정한 커밋, 나머지는 PR head다."""
        workspace = self.temp / f"workspace-{name}"
        shutil.rmtree(workspace, ignore_errors=True)
        if name != "prepare":
            shutil.copytree(self.work, workspace, symlinks=True)
            return workspace
        git(self.temp, "clone", "-q", "--no-checkout", str(self.source), str(workspace))
        git(workspace, "sparse-checkout", "set", "--no-cone", *block(steps("prepare")[0], "sparse-checkout").split())
        git(workspace, "update-ref", "HEAD", self.picked)
        git(workspace, "read-tree", "-m", "-u", self.picked)
        return workspace

    def run_job(self, name: str, context: dict[str, str]) -> JobDone:
        self.runner_temp = self.temp / f"runner-{name}"
        shutil.rmtree(self.runner_temp, ignore_errors=True)
        self.runner_temp.mkdir()
        workspace = self.workspace(name)
        context = {**context, "runner.temp": str(self.runner_temp)}
        ran, succeeded = [], True
        for lines in steps(name)[1:]:  # 첫 step은 checkout이다
            step_id = field(lines, "id")
            if not runs(lines, context, succeeded):
                context[f"steps.{step_id}.outcome"] = "skipped"
                continue
            ran.append(step_id)
            if (name, step_id) == self.broken:
                passed, outputs = False, {}
            else:
                passed, outputs = self.act(name, lines, context, workspace) if field(lines, "uses") else self.shell(lines, context, workspace)
            context[f"steps.{step_id}.outcome"] = "success" if passed else "failure"
            if passed or self.keeps_failed_outputs:
                context |= under(f"steps.{step_id}.outputs", outputs)
            succeeded &= passed or field(lines, "continue-on-error") == "true"
        return JobDone("success" if succeeded else "failure", ran, filled(mapping(job(name), "outputs"), context))

    def shell(self, lines: list[str], context: dict[str, str], workspace: Path) -> tuple[bool, dict[str, str]]:
        self.output.write_text("")
        has_env = any(line.strip() == "env:" for line in lines)
        env = {**git_env(self.temp), **self.ENV, "GITHUB_WORKSPACE": str(workspace), **(filled(mapping(lines, "env"), context) if has_env else {})}
        env["PATH"] = f"{self.temp / 'bin'}{os.pathsep}{env['PATH']}"
        done = self.run_step(lines, env, cwd=workspace)
        return done.returncode == 0, dict(line.split("=", 1) for line in self.output.read_text(encoding="utf-8").splitlines())

    def act(self, job_name: str, lines: list[str], context: dict[str, str], workspace: Path) -> tuple[bool, dict[str, str]]:
        action = field(lines, "uses").split("@", 1)[0]
        if action == "actions/upload-artifact":
            return self.upload(Path(filled(mapping(lines, "with"), context)["path"]))
        if action == "actions/download-artifact":
            inputs = filled(mapping(lines, "with"), context)
            self.assertEqual(inputs["artifact-ids"], self.ARTIFACT)
            shutil.copytree(self.artifact, workspace / inputs["path"], dirs_exist_ok=True)
            return True, {}
        self.assertEqual(action, "anthropics/claude-code-action")
        step_id = field(lines, "id")
        self.check_model_input(job_name, lines, context, workspace)
        record = self.runner_temp / EXECUTION_FILE
        # 대체 모델은 실행 기록을 남기지 못한다
        if step_id == "claude":
            record.write_text('[{"type": "result", "subtype": "success", "num_turns": 9, "total_cost_usd": 0.5}]', encoding="utf-8")
        else:
            self.assertFalse(record.exists())
        answer = self.answers[job_name].get(step_id, "")
        return bool(answer), {"structured_output": answer}

    def upload(self, source: Path) -> tuple[bool, dict[str, str]]:
        """`.`으로 시작하는 경로를 빼고 올린다. 올릴 파일이 없으면 실패한다."""
        files = [path for path in source.rglob("*") if path.is_file() and not re.search(r"/\.", str(path))]
        if self.upload_fails or not files:
            return False, {}
        self.assertEqual({path.parent for path in files}, {source})
        self.artifact.mkdir()
        for path in files:
            shutil.copy(path, self.artifact)
        return True, {"artifact-id": self.ARTIFACT}

    def check_model_input(self, job_name: str, lines: list[str], context: dict[str, str], workspace: Path) -> None:
        """모델이 받은 시스템 프롬프트, 스키마, 입력 파일을 확인한다."""
        stage, prompts, added = {
            "review": ("bug", "공통 지침 main\n\n\n루트 규칙 main\n", set()),
            "security": ("security", "공통 지침 main\n\n\n루트 규칙 main\n\n\n보안 지침 main\n", set()),
            "confirm": ("confirm", "공통 지침 main\n\n\n루트 규칙 main\n\n\n확인 지침 main\n", {"candidates.json"}),
        }[job_name]
        arguments = filled({"text": block(lines, "claude_args")}, context)["text"]
        prompt = re.search(r"--append-system-prompt-file (.*)", arguments)[1]
        self.assertEqual(Path(prompt).read_text(encoding="utf-8"), prompts)
        self.assertIn(f"--json-schema '{pr_review.schema_line(pr_review.STAGES[stage].schema)}'", arguments)
        collected = workspace / ".pr-review-input"
        self.assertEqual({path.name for path in collected.iterdir()}, {path.name for path in self.artifact.iterdir()} | added)
        self.assertIn("diff --git a/src/A.kt", (collected / "diff.patch").read_text(encoding="utf-8"))


class ConfirmJobTests(WorkflowRunner):
    """입력을 한 번 모아 넘기는 연결, confirm job의 권한, 상한, 조건과, 리뷰의 결과가 confirm을 거쳐 post까지 가는 연결."""

    ANSWER = json.dumps({"decisions": [{"id": "C1", "decision": "기각", "note": "까닭", "same_as": ""}]}, ensure_ascii=False)
    PREPARE_RAN = ["main_sha", "collect", "upload"]
    REVIEW_RAN = ["extract", "clear_input", "input", "stage", "claude", "usage"]

    def test_permissions_are_read_only_and_only_the_model_token_is_secret(self):
        for name in MODEL_JOBS:
            with self.subTest(job=name):
                permissions = mapping(job(name), "permissions")
                self.assertEqual(permissions, mapping(job("review"), "permissions"))
                self.assertEqual(set(permissions.values()), {"read"})
                self.assertEqual(set(re.findall(r"secrets\.(\w+)", "\n".join(job(name)))), {"CLAUDE_CODE_OAUTH_TOKEN"})

    def test_only_post_can_write_and_it_receives_no_artifact(self):
        names = [line.strip(" :") for line in children(WORKFLOW, key_line(WORKFLOW, "jobs", 0)) if indent(line) == 2 and "#" not in line]
        self.assertEqual(names, ["prepare", *MODEL_JOBS, "post"])
        writers = [name for name in names if "write" in mapping(job(name), "permissions").values()]
        self.assertEqual(writers, ["post"])
        used = [field(lines, "uses").split("@")[0] for lines in steps("post") if field(lines, "uses")]
        self.assertEqual(used, ["actions/checkout"])

    def test_input_steps_are_the_same_as_in_review(self):
        for step_id in ("extract", "clear_input"):
            with self.subTest(step=step_id):
                self.assertEqual(run_text(step(step_id, "confirm")), run_text(step(step_id)))
        self.assertEqual(mapping(step("extract", "confirm"), "env"), mapping(step("extract"), "env"))
        self.assertEqual(field(step("input", "confirm"), "uses"), field(step("input"), "uses"))
        self.assertEqual(mapping(step("input", "confirm"), "with"), mapping(step("input"), "with"))
        self.assertEqual(mapping(steps("confirm")[0], "with"), mapping(steps("review")[0], "with"))

    def test_every_model_step_takes_the_same_arguments(self):
        own = {"--model", "--append-system-prompt-file", "--json-schema"}
        seen = []
        for job_name in MODEL_JOBS:
            for step_id, model in self.MODEL_STEPS.items():
                with self.subTest(job=job_name, step=step_id):
                    lines = step(step_id, job_name)
                    arguments = dict(line.split(" ", 1) for line in block(lines, "claude_args").splitlines())
                    self.assertEqual(arguments["--model"], f"${{{{ env.{model} }}}}")
                    self.assertLessEqual(own, set(arguments))
                    shared = {name: text for name, text in arguments.items() if name not in own}
                    seen.append((value(lines, "uses"), mapping(lines, "with"), shared))
        self.assertEqual(seen, [seen[0]] * 6)
        self.assertEqual(block(step("claude", "confirm"), "prompt"), block(step("claude_fallback", "confirm"), "prompt"))

    def test_steps_end_before_the_job_does(self):
        for name in MODEL_JOBS:
            with self.subTest(job=name):
                minutes = [int(field(lines, "timeout-minutes")) for lines in steps(name)]
                self.assertLess(sum(minutes), int(field(job(name), "timeout-minutes")))

    def test_failed_models_do_not_fail_the_job(self):
        for step_id in self.MODEL_STEPS:
            with self.subTest(step=step_id):
                self.assertEqual(field(step(step_id, "confirm"), "continue-on-error"), "true")

    def test_new_run_cancels_only_the_confirm_of_the_old_run(self):
        groups = {name: mapping(job(name), "concurrency") for name in (*MODEL_JOBS, "post")}
        self.assertEqual(groups["confirm"], {
            "group": "pr-review-confirm-${{ github.event.pull_request.number }}", "cancel-in-progress": "true",
        })
        self.assertEqual(len({group["group"] for group in groups.values()}), 4)

    def test_runs_of_one_commit_wait_for_each_other(self):
        concurrency = mapping(WORKFLOW, "concurrency", depth=0)
        self.assertEqual(concurrency["cancel-in-progress"], "false")
        groups = {
            filled(concurrency, {"github.event.pull_request.number": number, "github.event.pull_request.head.sha": sha})["group"]
            for number in ("7", "8") for sha in ("a" * 40, "b" * 40)
        }
        self.assertEqual(groups, {f"pr-review-run-{number}-{sha * 40}" for number in "78" for sha in "ab"})

    def test_reviewers_run_only_with_an_input(self):
        for prepare in RESULTS:
            for skip in ("false", "", "true"):
                for artifact in (self.ARTIFACT, ""):
                    with self.subTest(prepare=prepare, skip=skip, artifact=artifact):
                        outputs = {"prepare.outputs.skip": skip, "prepare.outputs.artifact": artifact}
                        expected = prepare == "success" and skip != "true" and artifact != ""
                        for name in REVIEWERS:
                            self.assertEqual(job_runs(name, {"prepare": prepare}, outputs), expected, name)

    def test_pull_request_of_a_fork_runs_no_job(self):
        context = {"github.repository": "o/r", "github.event.pull_request.head.repo.full_name": "fork/r"}
        self.assertFalse(runs(job("prepare"), context))
        self.assertEqual([name for name in (*MODEL_JOBS, "post") if job_runs(name, dict.fromkeys(("prepare", *MODEL_JOBS), "skipped"))], [])

    def test_model_jobs_do_not_run_for_a_fork_even_when_the_needed_jobs_succeeded(self):
        results = dict.fromkeys(("prepare", *REVIEWERS), "success")
        outputs = {
            "prepare.outputs.skip": "false", "prepare.outputs.artifact": self.ARTIFACT,
            **{f"{name}.outputs.result": "{}" for name in REVIEWERS},
        }
        for source in ("o/r", "fork/r"):
            for name in MODEL_JOBS:
                with self.subTest(source=source, job=name):
                    self.assertEqual(job_runs(name, results, outputs, source), source == "o/r")

    def test_prepared_outputs_reach_the_other_jobs(self):
        written = {
            "steps.main_sha.outputs.sha": "커밋", "steps.collect.outputs.skip": "false", "steps.collect.outputs.seen": "31",
            "steps.collect.outputs.version": "3d18bc3ea85af2ae", "steps.upload.outputs.artifact-id": self.ARTIFACT,
        }
        outputs = filled(mapping(job("prepare"), "outputs"), written)
        self.assertEqual(outputs, {"sha": "커밋", "skip": "false", "seen": "31", "version": "3d18bc3ea85af2ae", "artifact": self.ARTIFACT})
        context = under("needs.prepare.outputs", outputs)
        for job_name in MODEL_JOBS:
            with self.subTest(job=job_name):
                self.assertEqual(filled(mapping(step("input", job_name), "with"), context), {"artifact-ids": self.ARTIFACT, "path": ".pr-review-input"})
                for step_id in ("extract", "stage"):
                    self.assertEqual(filled(mapping(step(step_id, job_name), "env"), context), {"REVIEW_SHA": "커밋"})
        env = filled(mapping(job("post"), "env"), context)
        self.assertEqual((env["PR_REVIEW_SEEN"], env["PR_REVIEW_VERSION"]), ("31", "3d18bc3ea85af2ae"))
        self.assertEqual(filled(mapping(job("post"), "with"), context)["ref"], "커밋")

    def test_collect_writes_every_output_that_prepare_reads(self):
        self.write_gh(DIFF, self.head)
        passed, outputs = self.shell(step("collect", "prepare"), self.needs({}), self.workspace("prepare"))
        self.assertTrue(passed)
        self.assertEqual(set(outputs), set(re.findall(r"steps\.collect\.outputs\.(\w+)", "\n".join(job("prepare")))))

    def test_uploaded_path_has_no_hidden_name_and_differs_by_attempt(self):
        inputs = mapping(step("upload", "prepare"), "with")
        path = filled(inputs, {"runner.temp": "/home/runner/work/_temp"})["path"]
        self.assertEqual([name for name in path.split("/") if name.startswith(".")], [])
        # collect가 쓰는 경로다
        self.assertIn(f'--out "{inputs["path"].replace("${{ runner.temp }}", "$RUNNER_TEMP")}"', run_text(step("collect", "prepare")))
        self.assertEqual((inputs["if-no-files-found"], inputs["retention-days"]), ("error", "1"))
        self.assertEqual(len({filled(inputs, {"github.run_attempt": attempt})["name"] for attempt in ("1", "2")}), 2)

    def test_committed_input_folder_or_link_is_removed_before_the_download(self):
        for job_name in MODEL_JOBS:
            order = [field(lines, "id") for lines in steps(job_name)]
            self.assertEqual(order.index("input"), order.index("clear_input") + 1)
            for kind in ("폴더", "링크", "끊긴 링크"):
                with self.subTest(job=job_name, kind=kind):
                    root = Path(tempfile.mkdtemp(dir=self.temp))
                    outside, workspace = root / "outside", root / "workspace"
                    workspace.mkdir()
                    outside.mkdir()
                    (outside / "kept").write_text("그대로")
                    committed = workspace / ".pr-review-input"
                    if kind == "폴더":
                        committed.mkdir()
                        (committed / "candidates.json").write_text("PR이 넣은 후보")
                    else:
                        committed.symlink_to(outside if kind == "링크" else root / "없음")
                    done = self.run_step(step("clear_input", job_name), cwd=workspace)
                    self.assertEqual(done.returncode, 0, done.stderr)
                    self.assertEqual(list(workspace.iterdir()), [])
                    self.assertEqual([path.read_text() for path in outside.iterdir()], ["그대로"])

    def test_candidates_and_post_expect_the_same_results(self):
        expected = mapping(step("candidates", "confirm"), "env")["PR_REVIEW_EXPECTED"]
        self.assertEqual(expected, mapping(job("post"), "env")["PR_REVIEW_EXPECTED"])
        self.assertEqual(expected, "bug,security,confirm")

    def test_post_gets_exactly_the_variables_it_reads(self):
        passed = {name for name in mapping(job("post"), "env") if name.startswith("PR_REVIEW_")}
        read = ReadNames({
            **os.environ, "PR_REVIEW_RESULT": bug_result("P1"), "PR_REVIEW_RESULT_SECURITY": bug_result("P1"),
            "PR_REVIEW_EXPECTED": "bug,security,confirm", "PR_REVIEW_VERSION": "none", "PR_REVIEW_SEEN": "0",
        })
        with mock.patch.object(pr_review, "gh", FakeGh()), mock.patch.object(os, "environ", read), contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(pr_review.post("o/r", 1, FakeGh().info["head"]["sha"]), 0)
        self.assertEqual(passed, {name for name in read.names if name.startswith("PR_REVIEW_")})

    def test_answer_of_the_primary_model_reaches_post(self):
        bug = bug_result("P1")
        done = self.run_workflow({"claude": bug}, {"claude": self.ANSWER})
        self.assertEqual({name: one.result for name, one in done.items()}, dict.fromkeys(("prepare", *MODEL_JOBS), "success"))
        self.assertEqual(done["prepare"].ran, self.PREPARE_RAN)
        for name in REVIEWERS:
            self.assertEqual(done[name].ran, self.REVIEW_RAN)
        self.assertEqual(done["confirm"].ran, ["extract", "clear_input", "input", "candidates", "stage", "claude", "usage"])
        self.assertTrue(self.post_runs(done))
        env = self.post_env(done)
        self.assertEqual(pr_review.read_results(env), {"bug": json.loads(bug), "security": json.loads(bug_result()), "confirm": json.loads(self.ANSWER)})
        for name in ("bug", "security", "confirm"):
            self.assertEqual(pr_review.read_usage(env, name), {
                "model": self.ENV["REVIEW_MODEL"], "turns": "9", "max_turns": "40", "subtype": "success", "cost": "0.5000",
            })
        self.assertEqual((env["PR_REVIEW_SEEN"], env["PR_REVIEW_OMITTED"]), ("0", "[]"))
        # 폴더를 지우고 입력을 푼 뒤에 candidates가 썼다. 순서가 바뀌면 PR이 넣은 파일이 남거나 후보가 지워진다
        self.assertEqual([item["id"] for item in self.candidates()], ["C1"])

    def test_fallback_model_runs_when_the_primary_has_no_answer(self):
        for answers in ({"claude_fallback": self.ANSWER}, {}):
            with self.subTest(answers=answers):
                done = self.run_workflow({"claude": bug_result("P1")}, answers)
                self.assertEqual(done["confirm"].ran, [
                    "extract", "clear_input", "input", "candidates", "stage", "claude", "clear_execution_file", "claude_fallback", "usage",
                ])
                self.assertEqual(done["confirm"].result, "success")
                self.assertTrue(self.post_runs(done))
                env = self.post_env(done)
                self.assertEqual(env["PR_REVIEW_RESULT_CONFIRM"], answers.get("claude_fallback", ""))
                self.assertEqual((env["PR_REVIEW_CONFIRM_MODEL"], env["PR_REVIEW_CONFIRM_TURNS"]), (self.ENV["REVIEW_FALLBACK_MODEL"], ""))

    def test_no_candidate_does_not_call_a_model(self):
        done = self.run_workflow({"claude": bug_result("P2")})
        self.assertEqual(done["confirm"].ran, ["extract", "clear_input", "input", "candidates", "usage"])
        self.assertEqual(self.candidates(), [])
        self.assertEqual(done["confirm"].outputs, {"result": "", **dict.fromkeys(USAGE_KEYS, "")})
        self.assertTrue(self.post_runs(done))

    def test_no_result_from_either_reviewer_skips_confirm_and_runs_post(self):
        done = self.run_workflow({}, security={})
        for name in REVIEWERS:
            self.assertEqual(done[name].ran, [*self.REVIEW_RAN[:-1], "clear_execution_file", "claude_fallback", "usage"])
        self.assertEqual([done[name].result for name in MODEL_JOBS], ["failure", "failure", "skipped"])
        self.assertTrue(self.post_runs(done))
        self.assertIsNone(pr_review.read_results(self.post_env(done)))

    def test_skipped_input_stops_every_later_job(self):
        done = self.run_workflow({"claude": bug_result("P1")}, pr_head="f" * 40)
        self.assertEqual((done["prepare"].result, done["prepare"].ran), ("success", ["main_sha", "collect"]))
        self.assertEqual([done[name].result for name in MODEL_JOBS], ["skipped"] * 3)
        self.assertFalse(self.post_runs(done))

    def test_failed_collect_or_upload_leaves_only_post(self):
        failures = {"collect": ({"diff": ""}, ["main_sha", "collect"]), "올리기": ({"upload_fails": True}, self.PREPARE_RAN)}
        for name, (failure, ran) in failures.items():
            for keeps in (True, False):
                with self.subTest(failed=name, keeps_failed_outputs=keeps):
                    done = self.run_workflow({"claude": bug_result("P1")}, keeps_failed_outputs=keeps, **failure)
                    self.assertEqual((done["prepare"].result, done["prepare"].ran), ("success", ran))
                    self.assertEqual(done["prepare"].outputs["artifact"], "")
                    self.assertEqual([done[name].result for name in MODEL_JOBS], ["skipped"] * 3)
                    self.assertTrue(self.post_runs(done))
                    self.assertIsNone(pr_review.read_results(self.post_env(done)))


class SecurityJobTests(WorkflowRunner):
    """security job이 review와 갈라지지 않고, 두 리뷰의 결과가 confirm과 post로 이어진다."""

    # 두 후보가 같은 결함이라는 답
    SAME_DEFECT = json.dumps({"decisions": [
        {"id": "C1", "decision": "유지", "note": "까닭", "same_as": ""}, {"id": "C2", "decision": "유지", "note": "까닭", "same_as": "C1"},
    ]}, ensure_ascii=False)

    def test_security_and_review_differ_only_in_the_stage_and_the_group(self):
        def written(name: str) -> list[str]:
            return [line for line in job(name) if line.strip() and not line.strip().startswith("#")]

        text = "\n".join(written("security"))
        for own, review in (
            ("  security:\n", "  review:\n"), ("stage --name security ", "stage --name bug "),
            ("group: pr-review-security-${{ github.event.pull_request.number }}", "group: pr-review-${{ github.event.pull_request.number }}"),
        ):
            self.assertEqual(text.count(own), 1, own)
            text = text.replace(own, review)
        self.assertEqual(text.split("\n"), written("review"))

    def test_confirm_runs_when_either_reviewer_has_a_result(self):
        self.assertEqual(field(job("confirm"), "needs"), "[prepare, review, security]")
        # 돌지 않은 job에는 output이 없다
        states = [(result, output) for result in RESULTS for output in ("{}", "") if result != "skipped" or not output]
        for review in states:
            for security in states:
                for skip in ("false", "", "true"):
                    with self.subTest(review=review, security=security, skip=skip):
                        outputs = {"prepare.outputs.skip": skip, "review.outputs.result": review[1], "security.outputs.result": security[1]}
                        results = {"prepare": "success", "review": review[0], "security": security[0]}
                        expected = skip != "true" and "cancelled" not in (review[0], security[0]) and "{}" in (review[1], security[1])
                        self.assertEqual(job_runs("confirm", results, outputs), expected)
                        self.assertFalse(job_runs("confirm", results, outputs, cancelled=True))

    def test_post_runs_unless_a_model_job_was_cancelled(self):
        self.assertEqual(field(job("post"), "needs"), "[prepare, review, security, confirm]")
        for prepare, review, security, confirm in itertools.product(RESULTS, repeat=4):
            # collect가 실패하면 skip이 비어 있다
            for skip in ("false", "", "true"):
                with self.subTest(prepare=prepare, review=review, security=security, confirm=confirm, skip=skip):
                    results = {"prepare": prepare, "review": review, "security": security, "confirm": confirm}
                    expected = prepare == "success" and skip != "true" and "cancelled" not in (review, security, confirm)
                    for output in ("{}", ""):
                        outputs = {"prepare.outputs.skip": skip, "review.outputs.result": output, "security.outputs.result": output}
                        self.assertEqual(job_runs("post", results, outputs), expected)

    def test_result_of_each_reviewer_has_its_own_variable(self):
        results = {"PR_REVIEW_RESULT": "${{ needs.review.outputs.result }}", "PR_REVIEW_RESULT_SECURITY": "${{ needs.security.outputs.result }}"}
        self.assertEqual(mapping(step("candidates", "confirm"), "env"), {**results, "PR_REVIEW_EXPECTED": "bug,security,confirm"})
        env = mapping(job("post"), "env")
        self.assertEqual({name: env[name] for name in results}, results)
        for name, stage in (("security", "SECURITY"), ("confirm", "CONFIRM")):
            for key in USAGE_KEYS:
                self.assertEqual(env[f"PR_REVIEW_{stage}_{key.upper()}"], f"${{{{ needs.{name}.outputs.{key} }}}}")
            self.assertEqual(env[f"PR_REVIEW_{stage}_MAX_TURNS"], "${{ env.REVIEW_MAX_TURNS }}")

    def test_findings_of_both_reviewers_reach_confirm_and_post(self):
        bug, security = bug_result("P1"), bug_result("P1", "P2")
        done = self.run_workflow({"claude": bug}, {"claude": self.SAME_DEFECT}, security={"claude": security})
        self.assertEqual([(item["id"], item["by"]) for item in self.candidates()], [("C1", ["bug"]), ("C2", ["security"])])
        results = pr_review.read_results(self.post_env(done))
        self.assertEqual(results, {"bug": json.loads(bug), "security": json.loads(security), "confirm": json.loads(self.SAME_DEFECT)})
        [published] = pr_review.build_review(results["bug"], None, self.head, {"src/A.kt"}, confirm=results["confirm"], security=results["security"])["new"]
        self.assertEqual(published["by"], ["bug", "security"])

    def test_one_reviewer_without_a_result_does_not_stop_confirm_or_post(self):
        found = {"claude": bug_result("P1")}
        for failed, answers, left in (("review", ({}, found), "security"), ("security", (found, {}), "bug")):
            with self.subTest(failed=failed):
                done = self.run_workflow(answers[0], {"claude": self.SAME_DEFECT}, security=answers[1])
                self.assertEqual((done[failed].result, done["confirm"].result), ("failure", "success"))
                self.assertEqual([item["by"] for item in self.candidates()], [[left]])
                self.assertTrue(self.post_runs(done))
                self.assertEqual(set(pr_review.read_results(self.post_env(done))), {left, "confirm"})

    def test_omitted_comes_from_security_when_review_failed_before_the_stage(self):
        done = self.run_workflow({"claude": bug_result()}, broken=("review", "input"))
        self.assertEqual((done["review"].result, done["review"].outputs["omitted"]), ("failure", ""))
        self.assertTrue(self.post_runs(done))
        self.assertEqual(self.post_env(done)["PR_REVIEW_OMITTED"], "[]")
        env = mapping(job("post"), "env")
        for review, security, passed in (('["a"]', '["b"]', '["a"]'), ("", '["b"]', '["b"]'), ('["a"]', "", '["a"]'), ("", "", "")):
            context = {"needs.review.outputs.omitted": review, "needs.security.outputs.omitted": security}
            self.assertEqual(filled(env, context)["PR_REVIEW_OMITTED"], passed)

    def test_longest_path_ends_before_the_skill_stops_waiting(self):
        def minutes(name: str) -> int:
            needed = re.findall(r"\w+", field(job(name), "needs"))
            return int(field(job(name), "timeout-minutes")) + max(map(minutes, needed), default=0)

        skill = (ROOT / ".agents" / "skills" / "pr-review" / "SKILL.md").read_text(encoding="utf-8")
        [waits] = re.findall(r"실행이 (\d+)분 안에 끝나지 않으면", skill)
        self.assertLess(minutes("post"), int(waits))


class CommandLineTests(unittest.TestCase):
    """하위 명령마다 받는 인자가 다르다."""

    PR = ["--repo", "o/r", "--pr", "7", "--head", "a" * 40]

    def test_collect_and_post_keep_their_arguments(self):
        with mock.patch.object(pr_review, "collect", return_value=0) as collect, mock.patch.object(pr_review, "post", return_value=1) as post:
            self.assertEqual(pr_review.main(["collect", *self.PR, "--out", "input"]), 0)
            self.assertEqual(pr_review.main(["post", *self.PR]), 1)
        collect.assert_called_once_with("o/r", 7, "a" * 40, Path("input"))
        post.assert_called_once_with("o/r", 7, "a" * 40)

    def test_stage_does_not_take_pr_arguments(self):
        stage = ["stage", "--name", "bug", "--ref", "a" * 40, "--input", ".", "--out", "system.md"]
        with mock.patch.object(pr_review, "stage") as called, contextlib.redirect_stderr(io.StringIO()):
            with self.assertRaises(SystemExit):
                pr_review.main([*stage, *self.PR])
        called.assert_not_called()


class MainCommitWiringTests(unittest.TestCase):
    """첫 job의 권한과 조건, 그 job이 정한 커밋을 뒤의 job이 쓰는 연결."""

    PREPARED = "${{ needs.prepare.outputs.sha }}"

    def test_prepare_job_reads_only(self):
        prepare = job("prepare")
        self.assertEqual(mapping(prepare, "permissions"), {"contents": "read", "pull-requests": "read", "issues": "read"})
        self.assertTrue(field(prepare, "timeout-minutes"))

    def test_every_checkout_keeps_no_credentials(self):
        checkouts = [number for number, line in enumerate(WORKFLOW) if "uses: actions/checkout@" in line]
        self.assertEqual(len(checkouts), 5)
        for number in checkouts:
            with self.subTest(line=number + 1):
                self.assertEqual(mapping(WORKFLOW[number:], "with").get("persist-credentials"), "false")

    def test_git_steps_run_with_pipefail(self):
        # shell을 적지 않은 step은 GitHub이 bash -e로 실행해 pipefail이 없다. 테스트의 BASH와 같은 셸이 되게 한다.
        for step_id, job_name in (("main_sha", "prepare"), *(("extract", name) for name in MODEL_JOBS)):
            with self.subTest(step=step_id, job=job_name):
                self.assertEqual(value(step(step_id, job_name), "shell"), "bash")

    def test_every_job_uses_the_prepared_commit(self):
        for job_name in (*MODEL_JOBS, "post"):
            self.assertIn("prepare", value(job(job_name), "needs"))
        self.assertEqual(mapping(job("post"), "with")["ref"], self.PREPARED)
        for job_name in MODEL_JOBS:
            for step_id in ("extract", "stage"):
                with self.subTest(job=job_name, step=step_id):
                    self.assertEqual(mapping(step(step_id, job_name), "env")["REVIEW_SHA"], self.PREPARED)


if __name__ == "__main__":
    unittest.main()
