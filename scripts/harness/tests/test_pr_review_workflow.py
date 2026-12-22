"""2단 검토 워크플로의 측정 값 step, main 커밋을 정하고 꺼내는 step, stage step, job 사이의 값 연결을 검사한다.
스크립트의 stage 명령이 내는 결과 스키마와 시스템 프롬프트, usage 명령이 내는 측정 값, 명령마다 필요한 인자만 받는지도 본다.

워크플로는 workflow_steps로 읽는다. step은 id로 찾고, run 블록은 GitHub처럼 셸에 넘겨 실행한다.
"""

from __future__ import annotations

import contextlib
import io
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import pr_review
import workflow_steps
from helpers import SCRIPTS_DIR
from workflow_steps import block, mapping, run_lines, value

ROOT = SCRIPTS_DIR.parent.parent
WORKFLOW = (ROOT / ".github" / "workflows" / "pr-review.yml").read_text(encoding="utf-8").split("\n")
COMMON = (ROOT / ".agents" / "pr-review-common.md").read_text(encoding="utf-8")
EXECUTION_FILE = "claude-execution-output.json"
USAGE_KEYS = ("model", "turns", "subtype", "cost")
# bash step을 실행하는 명령. GitHub이 shell: bash로 적은 step을 실행하는 명령과 같다
BASH = ["bash", "--noprofile", "--norc", "-eo", "pipefail"]


# pr_review.py가 import하는 모듈
MODULES = {f"scripts/harness/{name}": (SCRIPTS_DIR / name).read_text(encoding="utf-8") for name in ("check_docs.py", "_utils.py")}


def job(name: str) -> list[str]:
    return workflow_steps.job(WORKFLOW, name)


def step(step_id: str) -> list[str]:
    return workflow_steps.step(WORKFLOW, step_id)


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

    def run_step(self, step_id: str, command: list[str], env: dict | None = None, cwd: Path | None = None) -> subprocess.CompletedProcess:
        script = self.temp / f"{step_id}.script"
        script.write_text(block(step(step_id), "run"), encoding="utf-8")
        merged = {
            "PATH": os.environ["PATH"],
            "RUNNER_TEMP": str(self.runner_temp),
            "GITHUB_OUTPUT": str(self.output),
            **(env or {}),
        }
        return subprocess.run([*command, str(script)], capture_output=True, text=True, env=merged, cwd=cwd or self.temp)


class ClearExecutionFileTests(StepRunner):
    """대체 모델 앞에서 기본 모델의 실행 기록을 지운다."""

    def test_removes_the_record(self):
        record = self.runner_temp / EXECUTION_FILE
        record.write_text("[]")
        done = self.run_step("clear_execution_file", BASH)
        self.assertEqual(done.returncode, 0, done.stderr)
        self.assertFalse(record.exists())

    def test_succeeds_without_the_record(self):
        done = self.run_step("clear_execution_file", BASH)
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


class UsageCommandTests(StepRunner):
    """usage 명령이 실행 기록과 모델 단계의 outcome으로 측정 값을 GITHUB_OUTPUT에 쓴다. 워크플로의 step도 같은 글을 쓴다."""

    def check(self, written: str, record: str | None = "[]", claude: str = "success", fallback: str = "skipped") -> None:
        if record is not None:
            (self.runner_temp / EXECUTION_FILE).write_text(record, encoding="utf-8")
        env = {"CLAUDE_OUTCOME": claude, "FALLBACK_OUTCOME": fallback, "REVIEW_MODEL": "primary-model", "REVIEW_FALLBACK_MODEL": "fallback-model"}
        runner = {"PATH": os.environ["PATH"], "RUNNER_TEMP": str(self.runner_temp), "GITHUB_OUTPUT": str(self.output)}
        self.output.write_text("")
        done = subprocess.run([sys.executable, str(SCRIPTS_DIR / "pr_review.py"), "usage"], env={**runner, **env}, capture_output=True, text=True)
        self.assertEqual((done.returncode, done.stderr), (0, ""))
        self.assertEqual(self.output.read_text(encoding="utf-8"), written)
        self.output.write_text("")
        step_done = self.run_step("usage", [sys.executable], env)
        self.assertEqual(step_done.returncode, 0, step_done.stderr)
        self.assertEqual(self.output.read_text(encoding="utf-8"), written)

    def test_values_come_from_the_last_result(self):
        messages = [
            {"type": "result", "subtype": "error_during_execution", "num_turns": 1, "total_cost_usd": 0.01},
            {"type": "result", "subtype": "success", "num_turns": 12, "total_cost_usd": 0.5123},
            {"type": "assistant", "num_turns": 99},
            "글",
        ]
        self.check("model=primary-model\nturns=12\nsubtype=success\ncost=0.5123\n", json.dumps(messages))

    def test_record_that_is_missing_or_cannot_be_read_leaves_only_the_model(self):
        for record in (None, "", "{", "{}", "null", "[]", '[{"type": "assistant"}]'):
            with self.subTest(record=record):
                self.check("model=primary-model\nturns=\nsubtype=\ncost=\n", record)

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

    def test_value_with_a_line_break_does_not_add_an_output(self):
        messages = [{"type": "result", "subtype": "success\nmodel=other", "num_turns": "3\n", "total_cost_usd": "1\ncost=2"}]
        self.check("model=primary-model\nturns=\nsubtype=\ncost=\n", json.dumps(messages))

    def test_cost_has_four_decimals_or_is_empty(self):
        # 키는 실행 기록에 적히는 JSON 글이다
        costs = {
            "1.1494840000000002": "1.1495", "5e-05": "0.0001", "1.2e-03": "0.0012", "3": "3.0000",
            "true": "", "NaN": "", "Infinity": "", "null": "", '"0.5"': "", "1" + "0" * 400: "",
        }
        for raw, cost in costs.items():
            with self.subTest(raw=raw[:20]):
                self.check(f"model=primary-model\nturns=\nsubtype=\ncost={cost}\n", f'[{{"type": "result", "total_cost_usd": {raw}}}]')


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
        return self.run_step("main_sha", BASH, git_env(self.temp), cwd=repo)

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
        return self.run_step("extract", BASH, {**git_env(self.temp), "REVIEW_SHA": sha}, cwd=self.work)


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
        # collect가 만드는 디렉터리
        collected = self.work / ".pr-review-input"
        collected.mkdir()
        (collected / "changed-paths.json").write_text("[]", encoding="utf-8")
        return self.run_step("stage", BASH, {**git_env(self.temp), "REVIEW_SHA": sha}, cwd=self.work)

    def test_model_steps_take_the_schema_in_single_quotes(self):
        for step_id in self.MODEL_STEPS:
            with self.subTest(step=step_id):
                schemas = [line for line in block(step(step_id), "claude_args").splitlines() if "--json-schema" in line]
                self.assertEqual(schemas, ["--json-schema '${{ steps.stage.outputs.schema }}'"])

    def test_runs_after_collect_and_before_the_models_on_the_same_condition(self):
        review = job("review")
        lines = [review.index(f"        id: {step_id}") for step_id in ("extract", "collect", "stage", *self.MODEL_STEPS)]
        self.assertEqual(lines, sorted(lines))
        self.assertEqual(value(step("stage"), "if"), value(step("claude"), "if"))

    def test_failure_stops_the_model_steps(self):
        self.assertFalse([line for line in step("stage") if "continue-on-error" in line])
        for step_id in self.MODEL_STEPS:
            with self.subTest(step=step_id):
                self.assertNotRegex(value(step(step_id), "if"), r"\b(always|success|failure|cancelled)\s*\(")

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
        self.assertEqual(mapping(job("post"), "env")["PR_REVIEW_OMITTED"], "${{ needs.review.outputs.omitted }}")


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
    """첫 job의 권한과 조건, 그 job이 정한 커밋을 review와 post가 쓰는 연결."""

    PREPARED = "${{ needs.prepare.outputs.sha }}"

    def test_prepare_job_reads_only(self):
        prepare = job("prepare")
        self.assertEqual(mapping(prepare, "permissions"), {"contents": "read"})
        self.assertEqual(value(prepare, "if"), value(job("review"), "if"))
        self.assertTrue(value(prepare, "timeout-minutes"))

    def test_every_checkout_keeps_no_credentials(self):
        checkouts = [number for number, line in enumerate(WORKFLOW) if "uses: actions/checkout@" in line]
        self.assertEqual(len(checkouts), 3)
        for number in checkouts:
            with self.subTest(line=number + 1):
                self.assertEqual(mapping(WORKFLOW[number:], "with").get("persist-credentials"), "false")

    def test_git_steps_run_with_pipefail(self):
        # shell을 적지 않은 step은 GitHub이 bash -e로 실행해 pipefail이 없다. 테스트의 BASH와 같은 셸이 되게 한다.
        for step_id in ("main_sha", "extract"):
            with self.subTest(step=step_id):
                self.assertEqual(value(step(step_id), "shell"), "bash")

    def test_review_and_post_use_the_prepared_commit(self):
        self.assertIn("prepare", value(job("review"), "needs"))
        self.assertIn("prepare", value(job("post"), "needs"))
        self.assertIn("needs.prepare.result == 'success'", value(job("post"), "if"))
        self.assertEqual(mapping(job("post"), "with")["ref"], self.PREPARED)
        self.assertEqual(mapping(step("extract"), "env")["REVIEW_SHA"], self.PREPARED)
        self.assertEqual(mapping(step("collect"), "env")["REVIEW_SHA"], self.PREPARED)


if __name__ == "__main__":
    unittest.main()
