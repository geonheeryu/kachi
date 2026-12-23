"""채점 세트의 실행기를 가짜 claude와 임시 저장소로 검사한다. 실제 모델을 부르지 않는다."""

from __future__ import annotations

import dataclasses
import json
import os
import re
import shlex
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

import pr_review
import workflow_steps
from helpers import SCRIPTS_DIR, Repo, git
from review_eval import run

ROOT = SCRIPTS_DIR.parent.parent
RUN = SCRIPTS_DIR / "review_eval" / "run.py"
WORKFLOW_PATH = ".github/workflows/pr-review.yml"
CURRENT_WORKFLOW = (ROOT / WORKFLOW_PATH).read_text(encoding="utf-8")
# 보안 리뷰를 기대하지 않는 앞 단계의 워크플로. SecurityTests 밖의 테스트는 이 워크플로를 채점한다
WORKFLOW = CURRENT_WORKFLOW.replace("PR_REVIEW_EXPECTED: bug,security,confirm\n", "PR_REVIEW_EXPECTED: bug,confirm\n")
SCRIPT = (SCRIPTS_DIR / "pr_review.py").read_text(encoding="utf-8")
# pr_review.py가 import하는 모듈
MODULES = ("check_docs.py", "_utils.py")
TOKEN = "oauth-token-for-test"
CASE_ID = "case-id-not-for-the-bot"
ANSWER = "봇에게 보이면 안 되는 정답이다."
SOURCE = "src/A.kt"
EXPECTED = "PR_REVIEW_EXPECTED: bug,confirm\n"
JUDGE = "judge-model"

# 부른 차례대로 REVIEWS, SECURITIES, CONFIRMS, JUDGES의 답을 내고, 받은 것을 CALLS에 적는 실행 파일.
# CONFIRMS가 비어 있으면 확인 호출은 모든 후보에 `유지`로 답한다
FAKE_BOT = """#!{python} -IS
import json, os, signal, sys
from pathlib import Path

REVIEWS = {reviews!r}
SECURITIES = {securities!r}
CONFIRMS = {confirms!r}
JUDGES = {judges!r}
CALLS = Path({calls!r})
schema = json.loads(sys.argv[sys.argv.index("--json-schema") + 1])
role = {{"findings": "review", "decisions": "confirm", "same": "judge"}}[next(iter(schema["properties"]))]
if role == "review" and "보안 지침" in Path(sys.argv[sys.argv.index("--append-system-prompt-file") + 1]).read_text(encoding="utf-8"):
    role = "security"
number = len(list(CALLS.glob(role + "-*")))
config = Path(os.environ["CLAUDE_CONFIG_DIR"])
inputs = Path(".pr-review-input")
record = {{
    "args": sys.argv[1:],
    "env": dict(os.environ),
    "cwd": os.getcwd(),
    "prompt": sys.stdin.buffer.read().decode("utf-8"),
    "inputs": {{path.name: path.read_text(encoding="utf-8") for path in inputs.iterdir()}} if inputs.is_dir() else {{}},
    "config": sorted(os.listdir(config)),
}}
if role != "judge":
    record["system"] = Path(sys.argv[sys.argv.index("--append-system-prompt-file") + 1]).read_text(encoding="utf-8")
    record["answers"] = [str(path) for path in Path(os.environ["TMPDIR"]).rglob("review_eval")]
    record["source"] = Path({source!r}).read_text(encoding="utf-8")
(CALLS / f"{{role}}-{{number}}").write_text(json.dumps(record), encoding="utf-8")
(config / "history.jsonl").write_text("앞 호출의 기록", encoding="utf-8")
replies = {{"review": REVIEWS, "security": SECURITIES, "confirm": CONFIRMS, "judge": JUDGES}}[role]
if role == "confirm" and not CONFIRMS:
    candidates = json.loads(record["inputs"]["candidates.json"])
    replies = {{number: {{"decisions": [{{"id": c["id"], "decision": "유지", "note": "까닭", "same_as": ""}} for c in candidates]}}}}
reply = replies[number]
if reply == "hang":
    signal.pause()
if reply == "leak":
    print(os.environ["CLAUDE_CODE_OAUTH_TOKEN"])
    print("봇이 낸 까닭", os.environ["CLAUDE_CODE_OAUTH_TOKEN"], file=sys.stderr)
    sys.exit(1)
print(json.dumps({{"type": "result", "subtype": "success", "total_cost_usd": 0.25, "structured_output": reply}}))
"""


def finding(grade: str = "P1", line: int = 2, title: str = "title") -> dict:
    return {
        "grade": grade, "path": SOURCE, "line": line, title: "중복 발송", "when": "재전달", "why": f"{SOURCE}:{line}",
        "rule": "", "kind": "재전달·멱등",
    }


def result(*findings: dict) -> dict:
    return {"findings": list(findings), "pre_existing": [], "previous": [], "questions": [], "reviewed": "diff", "unverified": []}


def decisions(**answers: str) -> dict:
    """후보 번호마다의 확인 답."""
    return {"decisions": [{"id": number, "decision": answer, "note": "확인한 까닭", "same_as": ""} for number, answer in answers.items()]}


def same(*numbers: str) -> dict:
    return {"same": list(numbers)}


NOTHING = {"findings": "목록이 아니다"}


def option(args: list[str], name: str) -> str:
    return args[args.index(name) + 1]


class History:
    """기준 커밋과 사례의 커밋이 든 임시 저장소. 모듈의 테스트가 하나를 함께 쓴다."""

    def __init__(self):
        self.repo = Repo()
        self.root = self.repo.root
        long_file = "".join(f"{number}\n" for number in range(40))
        self.repo.write(SOURCE, "하나\n")
        self.repo.write("src/B.kt", long_file)
        self.base = self.repo.commit("base")
        self.repo.write(SOURCE, "하나\n둘\n셋\n")
        self.repo.write("src/B.kt", long_file + "끝\n")
        self.review = self.repo.commit(f"{CASE_ID} {ANSWER}")
        git("update-ref", "refs/remotes/origin/main", "HEAD", cwd=self.root)
        self.repo.write(".agents/pr-review-common.md", "공통 지침\n")
        self.repo.write(".agents/pr-review-security.md", "보안 지침\n")
        self.repo.write(".agents/pr-review-confirm.md", "확인 지침\n")
        self.repo.write("REVIEW.md", "루트 규칙\n")
        self.repo.write(WORKFLOW_PATH, WORKFLOW)
        self.repo.write("scripts/harness/review_eval/cases/a.json", ANSWER)
        self.repo.write("scripts/harness/pr_review.py", SCRIPT)
        for name in MODULES:
            self.repo.write(f"scripts/harness/{name}", (SCRIPTS_DIR / name).read_text(encoding="utf-8"))
        self.config = self.repo.commit("기준")
        self.with_security = self.config_with(WORKFLOW_PATH, CURRENT_WORKFLOW)

    def config_with(self, path: str, text: str) -> str:
        """기준 커밋에서 파일 하나만 다른 커밋. HEAD는 기준 커밋으로 되돌린다."""
        self.repo.write(path, text)
        changed = self.repo.commit(f"{path} 변경")
        git("reset", "-q", "--hard", self.config, cwd=self.root)
        return changed


def setUpModule():
    global history
    history = History()
    unittest.addModuleCleanup(history.repo.cleanup)


class EvalTestCase(unittest.TestCase):
    def setUp(self):
        self.temp = Path(tempfile.mkdtemp(prefix="review-eval-test-"))
        self.addCleanup(shutil.rmtree, self.temp, ignore_errors=True)
        self.cases, self.calls, self.tmpdir = (self.temp / name for name in ("cases", "calls", "tmp"))
        for directory in (self.cases, self.calls, self.tmpdir):
            directory.mkdir()

    def case(self, name: str = CASE_ID, **changed) -> dict:
        written = {
            "id": name, "kind": "defect", "source_pr": 7, "base_commit": history.base, "review_commit": history.review,
            "answer": ANSWER, "locations": [{"path": SOURCE, "start": 2, "end": 3}], "rule": "REVIEW.md: 중복 발송", **changed,
        }
        (self.cases / f"{name}.json").write_text(json.dumps(written, ensure_ascii=False), encoding="utf-8")
        return written

    def control(self, name: str = "control") -> dict:
        return self.case(name, kind="control", answer="", locations=[], rule="")

    def bot(self, reviews: list, judges: list, confirms: list, securities: list) -> Path:
        path = self.temp / "fake-claude"
        path.write_text(
            FAKE_BOT.format(
                python=sys.executable, reviews=list(reviews), judges=list(judges), confirms=list(confirms), securities=list(securities),
                calls=str(self.calls), source=SOURCE,
            ),
            encoding="utf-8",
        )
        path.chmod(0o755)
        return path

    def run_eval(
        self, *args: str, reviews: list = (), judges: list = (), confirms: list = (), securities: list = (), env: dict | None = None,
    ) -> subprocess.CompletedProcess:
        merged = {
            "PATH": os.environ["PATH"], "HOME": str(self.temp), "TMPDIR": str(self.tmpdir),
            "CLAUDE_BIN": str(self.bot(reviews, judges, confirms, securities)), "CLAUDE_CODE_OAUTH_TOKEN": TOKEN, **(env or {}),
        }
        command = [sys.executable, str(RUN), "--repo-dir", str(history.root), "--cases", str(self.cases), *args]
        return subprocess.run(command, env=merged, cwd=self.temp, capture_output=True, text=True, encoding="utf-8")

    def score(self, *args: str, **options) -> subprocess.CompletedProcess:
        runs = str(len(options.get("reviews", ())) or 1)
        return self.run_eval("--judge-model", JUDGE, "--runs", runs, *args, **options)

    def recorded(self, role: str) -> list[dict]:
        return [json.loads(path.read_text(encoding="utf-8")) for path in sorted(self.calls.glob(f"{role}-*"))]

    def forget_calls(self) -> None:
        shutil.rmtree(self.calls)
        self.calls.mkdir()

    def assert_scored(self, done: subprocess.CompletedProcess, line: str) -> None:
        self.assertEqual(done.returncode, 0, done.stderr)
        self.assertIn(line, done.stdout.splitlines()[0])

    def assert_fails_without_calls(self, done: subprocess.CompletedProcess, reason: str) -> None:
        self.assertEqual(done.returncode, 1, done.stderr)
        self.assertIn(reason, done.stderr)
        self.assertNotIn("Traceback", done.stderr)
        self.assertEqual(list(self.calls.iterdir()), [])


class CaseFileTests(EvalTestCase):
    FIELDS = {"id", "kind", "source_pr", "base_commit", "review_commit", "answer", "locations", "rule"}

    def test_stored_cases_have_every_field(self):
        paths = sorted((SCRIPTS_DIR / "review_eval" / "cases").iterdir())
        self.assertTrue(paths)
        for path in paths:
            with self.subTest(path=path.name):
                case = json.loads(path.read_text(encoding="utf-8"))
                self.assertEqual(set(case), self.FIELDS)
                self.assertEqual(path.name, f"{case['id']}.json")
                self.assertIn(case["kind"], ("defect", "control"))
                for name in ("base_commit", "review_commit"):
                    self.assertRegex(case[name], r"\A[0-9a-f]{40}\Z")
        self.assertEqual(len(run.load_cases(paths[0].parent)), len(paths))

    def assert_rejected(self, **changed) -> None:
        self.case("wrong", **changed)
        with self.assertRaisesRegex(run.EvalError, r"^wrong\.json: "):
            run.load_cases(self.cases)

    def test_malformed_case_is_named(self):
        wrong = {
            "id": "다른-id", "kind": "other", "source_pr": "7", "base_commit": "abc", "review_commit": "A" * 40,
            "answer": "", "locations": [{"path": SOURCE, "start": 3, "end": 2}], "rule": None, "extra": 1,
        }
        for name, value in wrong.items():
            with self.subTest(field=name):
                self.assert_rejected(**{name: value})

    def test_control_has_no_answer(self):
        self.assert_rejected(kind="control")

    def test_no_case_ends_with_zero(self):
        done = self.run_eval()
        self.assertEqual((done.returncode, done.stdout), (0, "채점 사례 없음\n"))

    def test_case_with_a_link_out_of_the_repository(self):
        os.symlink("/etc/hosts", history.root / "outside")
        linked = history.repo.commit("저장소 밖을 가리키는 링크")
        git("reset", "-q", "--hard", history.config, cwd=history.root)
        self.case(review_commit=linked)
        self.assert_fails_without_calls(self.score(), "outside")


class BotCallTests(EvalTestCase):
    """봇이 워크플로와 같은 인자와 입력을 받고, 그 밖의 것은 받지 않는다."""

    def workflow_arguments(self, job: str = "review") -> list[str]:
        lines = WORKFLOW.split("\n")
        text = workflow_steps.block(workflow_steps.step(workflow_steps.job(lines, job), "claude"), "claude_args")
        for name, value in workflow_steps.mapping(lines, "env", depth=0).items():
            text = text.replace("${{ env." + name + " }}", value)
        return shlex.split(text)

    def test_arguments_come_from_the_workflow(self):
        self.case()
        done = self.score(reviews=[result()])
        self.assertEqual(done.returncode, 0, done.stderr)
        [call] = self.recorded("review")
        expected = self.workflow_arguments()
        for name in ("--model", "--max-turns", "--allowedTools", "--disallowedTools", "--setting-sources", "--permission-mode"):
            with self.subTest(option=name):
                self.assertEqual(option(call["args"], name), option(expected, name))
        self.assertIn("너는 CI의 PR 검토 봇이다.", call["prompt"])
        self.assertEqual(call["system"], "공통 지침\n\n\n루트 규칙\n")

    def test_confirm_call_comes_from_the_confirm_job(self):
        self.case()
        # 두 job의 턴 상한이 다른 워크플로
        lines = WORKFLOW.split("\n")
        at = workflow_steps.key_line(lines, "confirm", depth=2)
        text = "\n".join(lines[:at] + ["\n".join(lines[at:]).replace("--max-turns ${{ env.REVIEW_MAX_TURNS }}", "--max-turns 7")])
        done = self.score("--config-ref", history.config_with(WORKFLOW_PATH, text), reviews=[result(finding())], judges=[same()])
        self.assertEqual(done.returncode, 0, done.stderr)
        [review], [call] = self.recorded("review"), self.recorded("confirm")
        self.assertEqual((option(review["args"], "--max-turns"), option(call["args"], "--max-turns")), ("40", "7"))
        expected = self.workflow_arguments("confirm")
        for name in ("--model", "--allowedTools", "--disallowedTools", "--setting-sources", "--permission-mode"):
            with self.subTest(option=name):
                self.assertEqual(option(call["args"], name), option(expected, name))
        self.assertIn("확인 호출을 맡는다.", call["prompt"])
        self.assertEqual(call["system"], "공통 지침\n\n\n루트 규칙\n\n\n확인 지침\n")
        self.assertEqual(set(call["inputs"]) - set(review["inputs"]), {"candidates.json"})
        self.assertEqual([c["id"] for c in json.loads(call["inputs"]["candidates.json"])], ["C1"])
        self.assertEqual(call["answers"], [])

    def test_time_limit_is_the_one_of_the_model_step_or_of_the_job(self):
        config = run.Config(history.root, history.config, history.root, WORKFLOW.split("\n"), "bug,confirm")
        self.assertEqual((config.timeout("bug"), config.timeout("confirm")), (10 * 60, 10 * 60))
        unbounded = re.sub(r"^        timeout-minutes: .*\n", "", WORKFLOW, flags=re.M)
        self.assertEqual(dataclasses.replace(config, workflow=unbounded.split("\n")).timeout("bug"), 30 * 60)
        self.assertEqual(dataclasses.replace(config, limit=0.3).timeout("confirm"), 0.3)
        # 리뷰어마다 자기 단계의 상한을 읽는다
        lines = CURRENT_WORKFLOW.split("\n")
        at = workflow_steps.key_line(lines, "security", depth=2)
        slower = lines[:at] + ["\n".join(lines[at:]).replace("timeout-minutes: 10", "timeout-minutes: 7", 1)]
        current = dataclasses.replace(config, workflow="\n".join(slower).split("\n"), expected="bug,security,confirm")
        self.assertEqual((current.timeout("bug"), current.timeout("security"), current.timeout("confirm")), (10 * 60, 7 * 60, 10 * 60))

    def test_temporary_directory_with_a_space_and_a_quote(self):
        self.case()
        directory = self.temp / "빈칸과 '따옴표"
        directory.mkdir()
        done = self.score(reviews=[result()], env={"TMPDIR": str(directory)})
        self.assertEqual(done.returncode, 0, done.stderr)
        [call] = self.recorded("review")
        self.assertIn(str(directory), option(call["args"], "--append-system-prompt-file"))
        self.assertEqual(call["system"], "공통 지침\n\n\n루트 규칙\n")

    def test_model_option_replaces_only_the_model(self):
        self.case()
        done = self.score("--model", "other-model", reviews=[result()])
        [call] = self.recorded("review")
        self.assertEqual(option(call["args"], "--model"), "other-model")
        self.assertEqual(option(call["args"], "--max-turns"), option(self.workflow_arguments(), "--max-turns"))
        self.assertIn("other-model", done.stdout.splitlines()[-1])

    def test_each_call_gets_only_its_input(self):
        self.case()
        shell = {"ANTHROPIC_API_KEY": "key", "CLAUDE_CODE_EFFORT_LEVEL": "max", "LANG": "C.UTF-8", "CLAUDE_CONFIG_DIR": str(self.temp)}
        self.score(reviews=[result(finding()), result(finding())], judges=[same(), same()], env=shell)
        reviews, judges = self.recorded("review"), self.recorded("judge")
        self.assertEqual((len(reviews), len(judges)), (2, 2))
        for call in reviews:
            self.assert_review_input(call)
        for call in judges:
            self.assert_judge_input(call)
        allowed = {"PATH", "HOME", "TMPDIR", "LANG", "LC_ALL", "CLAUDE_CONFIG_DIR", "CLAUDE_CODE_OAUTH_TOKEN"}
        by_the_system = {"__CF_USER_TEXT_ENCODING", "LC_CTYPE"}  # macOS와 파이썬이 넣는다
        for call in reviews + judges:
            self.assertEqual(set(call["env"]) - allowed - by_the_system, set())
            self.assertEqual(call["env"]["CLAUDE_CODE_OAUTH_TOKEN"], TOKEN)
            self.assertEqual(call["config"], [])
        self.assertEqual(len({call["env"]["CLAUDE_CONFIG_DIR"] for call in reviews + judges}), 4)

    def assert_review_input(self, call: dict) -> None:
        self.assertEqual(set(call["inputs"]), {"pr.md", "author-comments.md", "previous.json", "diff.patch", "changed-paths.json"})
        self.assertIn("회차: 1\n제목: \n", call["inputs"]["pr.md"])
        self.assertEqual(call["inputs"]["previous.json"], "[]")
        self.assertIn(f"+++ b/{SOURCE}\n", call["inputs"]["diff.patch"])
        self.assertEqual(call["source"], "하나\n둘\n셋\n")
        seen = json.dumps(call, ensure_ascii=False)
        self.assertNotIn(CASE_ID, seen)
        self.assertNotIn(ANSWER, seen)
        # 기준 커밋에 든 채점 세트도 봇이 도는 동안 임시 디렉터리에 없다
        self.assertEqual(call["answers"], [])

    def assert_judge_input(self, call: dict) -> None:
        self.assertEqual(option(call["args"], "--tools"), "")
        self.assertEqual(option(call["args"], "--model"), JUDGE)
        self.assertEqual(set(json.loads(option(call["args"], "--json-schema"))["properties"]), {"same"})
        for text in (ANSWER, f'"path": "{SOURCE}"', '"C-1"', '"R1-1"'):
            self.assertIn(text, call["prompt"])


class ConfigCommitTests(EvalTestCase):
    """기준 커밋을 쓰지 못하면 봇을 부르지 않는다. 쓸 수 있으면 그 커밋의 것만 쓴다."""

    def test_unknown_expression_in_the_workflow(self):
        self.case()
        written = "${{ env.REVIEW_MAX_TURNS }}"
        cases = {
            "${{ vars.TURNS }}": "vars.TURNS",
            "${{ inputs.turns || env.REVIEW_MAX_TURNS }}": "inputs.turns || env.REVIEW_MAX_TURNS",
            "${{ inputs.turns || '40' }}": "inputs.turns || '40'",
            "${{ inputs.turns ||\n              '40' }}": "inputs.turns || '40'",
            "${{ env.REVIEW_MAX_TURNS": "${{ env.REVIEW_MAX_TURNS",
            "${{env.REVIEW_MAX_TURNS}}": "${{env.REVIEW_MAX_TURNS}}",
        }
        for expression, said in cases.items():
            with self.subTest(expression=expression):
                changed = history.config_with(WORKFLOW_PATH, WORKFLOW.replace(f"--max-turns {written}", f"--max-turns {expression}"))
                self.assert_fails_without_calls(self.score("--config-ref", changed), said)

    def test_env_whose_value_is_another_expression(self):
        self.case()
        workflow = re.sub(r"^  REVIEW_MAX_TURNS: .*$", "  REVIEW_MAX_TURNS: ${{ vars.TURNS }}", WORKFLOW, flags=re.M)
        self.assertNotEqual(workflow, WORKFLOW)
        self.assert_fails_without_calls(self.score("--config-ref", history.config_with(WORKFLOW_PATH, workflow)), "env.REVIEW_MAX_TURNS")

    def test_workflow_without_the_model_step(self):
        self.case()
        changed = history.config_with(WORKFLOW_PATH, WORKFLOW.replace("id: claude\n", "id: other\n"))
        self.assert_fails_without_calls(self.score("--config-ref", changed), "id: claude")

    def test_workflow_that_expects_another_stage(self):
        self.case()
        for expected in ("bug,security", "security", ""):
            with self.subTest(expected=expected):
                changed = history.config_with(
                    WORKFLOW_PATH, WORKFLOW.replace(EXPECTED, f"PR_REVIEW_EXPECTED: {expected}\n")
                )
                self.assertNotEqual(changed, history.config)
                self.assert_fails_without_calls(self.score("--config-ref", changed), f"채점하지 못한다: {expected or '없음'}")

    def test_stage_that_the_workflow_does_not_expect_is_not_scored(self):
        self.case()
        self.assertIn("confirm", pr_review.STAGES)
        # 확인을 기대하지 않는 커밋의 스크립트에는 candidates가 없을 수 있다
        history.repo.write("scripts/harness/pr_review.py", SCRIPT.replace("def candidates(", "def listed_candidates("))
        changed = history.config_with(WORKFLOW_PATH, WORKFLOW.replace(EXPECTED, "PR_REVIEW_EXPECTED: bug\n"))
        done = self.score("--config-ref", changed, reviews=[result(finding())], judges=[same("C-1", "R1-1")])
        self.assert_scored(done, "후보 1/1 · 확인 뒤 - · 게시 1/1 · 위치 1/1 · 결과 없음 0 · 판정 실패 0 · 확인 실패 0/0 · 비용 $0.2500")
        self.assertEqual((len(self.recorded("review")), self.recorded("confirm")), (1, []))

    def test_expected_results_are_found_behind_another_env(self):
        self.case()
        changed = history.config_with(WORKFLOW_PATH, WORKFLOW.replace("  post:\n", "  post:\n    env:\n      OTHER: value\n"))
        self.assertNotEqual(changed, history.config)
        done = self.score("--config-ref", changed, reviews=[result(finding())], judges=[same("R1-1")])
        self.assert_scored(done, "확인 뒤 1/1")
        self.assertEqual(len(self.recorded("confirm")), 1)

    def test_missing_function(self):
        self.case()
        for name in ("write_input", "candidates"):
            with self.subTest(name=name):
                changed = history.config_with("scripts/harness/pr_review.py", SCRIPT.replace(f"def {name}(", "def renamed("))
                self.assert_fails_without_calls(self.score("--config-ref", changed), f"없다: {name}")

    def test_script_that_prints_something_else(self):
        self.case()
        changed = history.config_with("scripts/harness/pr_review.py", SCRIPT.replace("import argparse\n", "import argparse\nprint('다른 글')\n", 1))
        self.assert_fails_without_calls(self.score("--config-ref", changed), "JSON이 아닌 글")

    def test_each_commit_scores_with_its_own_schema_and_rules(self):
        self.case()
        # 제목 필드의 이름이 다르고 새 지적을 게시하지 않는 스크립트
        script = SCRIPT.replace('"title"', '"headline"').replace("NEW_LIMIT = 30", "NEW_LIMIT = 0")
        other = history.config_with("scripts/harness/pr_review.py", script)
        replies = {
            history.config: ("title", [result(finding()), result(finding(title="headline"))], "후보 1/2 · 확인 뒤 1/2 · 게시 1/2 · 위치 1/2 · 결과 없음 1"),
            other: ("headline", [result(finding(title="headline")), result(finding())], "후보 1/2 · 확인 뒤 0/2 · 게시 0/2 · 위치 1/2 · 결과 없음 1"),
        }
        for commit, (field, reviews, line) in replies.items():
            with self.subTest(field=field):
                numbers = ("C-1", "R1-1") if commit == history.config else ("C-1",)
                done = self.score("--config-ref", commit, reviews=reviews, judges=[same(*numbers)])
                self.assert_scored(done, line)
                self.assertIn(commit, done.stdout.splitlines()[-1])
                schema = json.loads(option(self.recorded("review")[0]["args"], "--json-schema"))
                self.assertIn(field, schema["properties"]["findings"]["items"]["properties"])
                [judged] = self.recorded("judge")
                self.assertIn(f'"{field}": "중복 발송"', judged["prompt"])
                self.forget_calls()


class TokenTests(EvalTestCase):
    def test_missing_token(self):
        self.case()
        self.assert_fails_without_calls(self.score(env={"CLAUDE_CODE_OAUTH_TOKEN": ""}), "CLAUDE_CODE_OAUTH_TOKEN")

    def test_token_in_the_output_of_a_failed_bot_is_hidden(self):
        self.case()
        done = self.score(reviews=[result(finding()), NOTHING, "leak"], judges=["leak"])
        self.assert_scored(done, "후보 0/2 · 확인 뒤 0/2 · 게시 0/2 · 위치 0/2 · 결과 없음 2 · 판정 실패 1")
        self.assertEqual(done.stderr.count("봇이 낸 까닭 [가림]"), 2)
        self.assertNotIn(TOKEN, done.stdout + done.stderr)


class ScoreTests(EvalTestCase):
    def test_counts_found_runs(self):
        self.case()
        reviews = [result(finding()), result(finding()), result(finding(line=1))]
        done = self.score(reviews=reviews, judges=[same("C-1", "R1-1"), same("C-1", "R1-1"), same()])
        self.assert_scored(done, f"{CASE_ID} 후보 2/3 · 확인 뒤 2/3 · 게시 2/3 · 위치 2/3 · 결과 없음 0 · 판정 실패 0 · 확인 실패 0/3 · 비용 $1.5000 · 규칙 REVIEW.md: 중복 발송")
        self.assertIn(JUDGE, done.stdout.splitlines()[-1])

    def test_failed_judge_is_counted_apart(self):
        self.case()
        reviews = [result(finding())] * 4
        done = self.score(reviews=reviews, judges=[same("C-1", "R1-1"), "leak", same("C-9"), {"same": "C-1"}])
        self.assert_scored(done, "후보 1/1 · 확인 뒤 1/1 · 게시 1/1 · 위치 1/1 · 결과 없음 0 · 판정 실패 3")

    def test_published_number_alone_counts_and_p2_is_not_published(self):
        self.case()
        # 지적이 없는 실행에서 판정 봇을 부르면 낼 답이 없어 판정 실패가 된다
        reviews = [result(finding()), result(finding("P2")), result()]
        done = self.score(reviews=reviews, judges=[same("R1-1"), same("C-1")])
        self.assert_scored(done, "후보 2/3 · 확인 뒤 1/3 · 게시 1/3 · 위치 2/3 · 결과 없음 0 · 판정 실패 0 · 확인 실패 0/1")
        judges = self.recorded("judge")
        self.assertEqual(len(judges), 2)
        self.assertNotIn("R1-1", judges[1]["prompt"])

    def test_control_lists_published_counts(self):
        self.control()
        done = self.score(reviews=[result(finding(), finding("P0"), finding("P2")), result(), NOTHING])
        self.assert_scored(done, "control 게시한 P0·P1 2, 0, 결과 없음 · 확인 실패 0/1 · 비용 $1.0000")
        self.assertEqual(self.recorded("judge"), [])

    def test_judge_model_is_required(self):
        self.case()
        done = self.run_eval()
        self.assertEqual(done.returncode, 2)
        self.assertIn("--judge-model", done.stderr)


class ConfirmTests(EvalTestCase):
    """확인 결과까지 반영한 게시를 채점한다."""

    def score_confirmed(self, grade: str, confirm: object, *numbers: str) -> subprocess.CompletedProcess:
        self.case()
        return self.score(reviews=[result(finding("P2", line=1), finding(grade))], confirms=[confirm], judges=[same(*numbers)])

    def test_rejected_p1_is_not_published(self):
        for answer in ("기각", "근거 없음"):
            with self.subTest(answer=answer):
                done = self.score_confirmed("P1", decisions(C1=answer), "C-2")
                self.assert_scored(done, "후보 1/1 · 확인 뒤 0/1 · 게시 0/1 · 위치 1/1 · 결과 없음 0 · 판정 실패 0 · 확인 실패 0/1 · 비용 $0.5000")
                self.forget_calls()

    def test_rejected_p0_is_published(self):
        for answer in ("기각", "근거 없음"):
            with self.subTest(answer=answer):
                done = self.score_confirmed("P0", decisions(C1=answer), "C-2", "R1-1")
                self.assert_scored(done, "후보 1/1 · 확인 뒤 0/1 · 게시 1/1")
                # 확인의 답이 판정을 흔들지 않게 한다
                self.assertNotIn("확인한 까닭", self.recorded("judge")[0]["prompt"])
                self.assertNotIn("confirm_mark", self.recorded("judge")[0]["prompt"])
                self.forget_calls()

    def test_only_the_answered_candidate_is_dropped(self):
        self.case()
        # 후보 번호는 P0부터 매긴다. C1은 둘째 지적이고, 판정 모델에 넘기는 C-1은 첫째 지적이다
        reviews = [result(finding("P1", line=1), finding("P0", line=2), finding("P1", line=3))] * 2
        confirms = [decisions(C1="유지", C2="기각", C3="유지"), decisions(C1="기각", C2="기각", C3="유지")]
        done = self.score(reviews=reviews, confirms=confirms, judges=[same("C-1"), same("C-2", "R1-1")])
        self.assert_scored(done, "후보 2/2 · 확인 뒤 0/2 · 게시 1/2")

    def test_failed_confirm_publishes_every_candidate(self):
        for reply in ("leak", NOTHING, {"decisions": []}, {"decisions": [{"id": "C1", "decision": "모름", "note": "글", "same_as": ""}]}):
            with self.subTest(reply=reply):
                done = self.score_confirmed("P1", reply, "C-2", "R1-1")
                self.assert_scored(done, "후보 1/1 · 확인 뒤 1/1 · 게시 1/1 · 위치 1/1 · 결과 없음 0 · 판정 실패 0 · 확인 실패 1/1")
                self.assertIn(f"{CASE_ID} 1번째 실행 확인 실패: ", done.stderr)
                self.assertNotIn(TOKEN, done.stdout + done.stderr)
                self.forget_calls()

    def test_run_without_a_candidate_does_not_call_confirm(self):
        self.case()
        done = self.score(reviews=[result(finding("P2")), result(finding()), NOTHING], judges=[same("C-1"), same("C-1", "R1-1")])
        self.assert_scored(done, "후보 2/3 · 확인 뒤 1/3 · 게시 1/3 · 위치 2/3 · 결과 없음 1 · 판정 실패 0 · 확인 실패 0/1 · 비용 $1.0000")
        self.assertEqual(len(self.recorded("confirm")), 1)


class SecurityTests(EvalTestCase):
    """보안 리뷰를 기대하는 커밋은 두 리뷰어의 결과를 합쳐 채점한다."""

    def score_both(self, reviews: list, securities: list, judges: list = (), **options) -> subprocess.CompletedProcess:
        return self.score("--config-ref", history.with_security, reviews=reviews, securities=securities, judges=judges, **options)

    def test_security_call_comes_from_the_security_job(self):
        self.case()
        done = self.score_both([result(finding())], [result(finding(line=3))], [same()])
        self.assertEqual(done.returncode, 0, done.stderr)
        [review], [security], [confirm] = (self.recorded(role) for role in ("review", "security", "confirm"))
        self.assertEqual(security["system"], "공통 지침\n\n\n루트 규칙\n\n\n보안 지침\n")
        self.assertEqual(security["inputs"], review["inputs"])
        self.assertEqual(security["prompt"], review["prompt"])
        for name in ("--model", "--max-turns", "--allowedTools", "--disallowedTools", "--setting-sources", "--permission-mode", "--json-schema"):
            with self.subTest(option=name):
                self.assertEqual(option(security["args"], name), option(review["args"], name))
        self.assertEqual([c["by"] for c in json.loads(confirm["inputs"]["candidates.json"])], [["bug"], ["security"]])

    def test_answer_from_either_reviewer_counts_once(self):
        self.case()
        # 판정에 넘기는 번호는 버그 리뷰의 지적부터 이어진다
        both = result(finding(line=1))
        judges = [same("C-2", "R1-2"), same("C-1", "C-2", "R1-1"), same("C-1", "R1-1"), same()]
        done = self.score_both([both] * 4, [result(finding(line=2))] * 4, judges)
        self.assert_scored(
            done, "후보 3/4 · 확인 뒤 3/4 · 게시 3/4 · 위치 4/4 · 결과 없음 0 · 판정 실패 0 · 확인 실패 0/4"
            " · 버그 후보 2/4 · 보안 후보 2/4 · 한쪽만 0/4 · 비용 $3.0000",
        )
        self.assertIn("버그 후보 2/4 · 보안 후보 2/4 · 한쪽만 0/4", done.stdout.splitlines()[-1])

    def test_only_security_finds_the_answer(self):
        self.case()
        done = self.score_both([result()], [result(finding())], [same("C-1", "R1-1")])
        self.assert_scored(done, "후보 1/1 · 확인 뒤 1/1 · 게시 1/1 · 위치 1/1 · 결과 없음 0 · 판정 실패 0 · 확인 실패 0/1 · 버그 후보 0/1 · 보안 후보 1/1 · 한쪽만 0/1")

    def test_run_with_one_result_is_scored_with_it(self):
        found, right = result(finding()), same("C-1", "R1-1")
        for reply in ("leak", NOTHING):
            for reviews, securities, counts, label in (([reply], [found], (0, 1), "버그 리뷰"), ([found], [reply], (1, 0), "보안 리뷰")):
                with self.subTest(reply=reply, failed=label):
                    self.case()
                    done = self.score_both(reviews, securities, [right])
                    self.assert_scored(
                        done, "후보 1/1 · 확인 뒤 1/1 · 게시 1/1 · 위치 1/1 · 결과 없음 0 · 판정 실패 0 · 확인 실패 0/1"
                        f" · 버그 후보 {counts[0]}/1 · 보안 후보 {counts[1]}/1 · 한쪽만 1/1",
                    )
                    self.assertIn(f"{CASE_ID} 1번째 실행 {label} 결과 없음: ", done.stderr)
                    self.assertNotIn(TOKEN, done.stdout + done.stderr)
                    self.forget_calls()

    def test_run_without_any_result_is_counted_apart(self):
        self.case()
        done = self.score_both([NOTHING, result()], ["leak", NOTHING])
        self.assert_scored(done, "후보 0/2 · 확인 뒤 0/2 · 게시 0/2 · 위치 0/2 · 결과 없음 1 · 판정 실패 0 · 확인 실패 0/0 · 버그 후보 0/2 · 보안 후보 0/2 · 한쪽만 1/2 · 비용 $0.7500")

    def test_control_lists_one_sided_runs(self):
        self.control()
        done = self.score_both([result(finding()), result()], [result(finding("P0")), "leak"])
        self.assert_scored(done, "control 게시한 P0·P1 2, 0 · 확인 실패 0/1 · 한쪽만 1/2 · 비용 $1.0000")

    def test_commit_without_security_does_not_call_it(self):
        self.case()
        done = self.score(reviews=[result(finding())], judges=[same("C-1", "R1-1")])
        self.assert_scored(done, "확인 실패 0/1 · 비용 $0.5000")
        self.assertEqual(self.recorded("security"), [])


class LeftoverTests(EvalTestCase):
    def test_nothing_is_left_after_success_failure_and_timeout(self):
        self.case()
        before = git("worktree", "list", cwd=history.root)
        for name, reviews, args in (("성공과 봇 실패", [result(), "leak"], ()), ("시간 초과", ["hang"], ("--timeout", "0.3"))):
            with self.subTest(name=name):
                done = self.score(*args, reviews=reviews)
                self.assert_scored(done, "결과 없음 1")
                self.assertEqual(list(self.tmpdir.iterdir()), [])
                self.assertEqual(git("worktree", "list", cwd=history.root), before)
                self.assertEqual(git("status", "--porcelain", cwd=history.root), "")
                self.forget_calls()


class CheckTests(EvalTestCase):
    def test_passes_without_calling_a_model(self):
        self.case()
        self.control()
        done = self.run_eval("--check", env={"CLAUDE_CODE_OAUTH_TOKEN": ""})
        self.assertEqual(done.returncode, 0, done.stderr)
        self.assertEqual(list(self.calls.iterdir()), [])

    def test_names_the_file_of_each_problem(self):
        self.case("missing", review_commit="0" * 40)
        self.case("unreachable", review_commit=history.config)
        self.case("no-file", locations=[{"path": "src/C.kt", "start": 1, "end": 1}])
        self.case("past-end", locations=[{"path": SOURCE, "start": 3, "end": 4}])
        self.case("outside", locations=[{"path": "src/B.kt", "start": 5, "end": 5}])
        self.case("untouched", locations=[{"path": "README.md", "start": 1, "end": 1}])
        self.case("good", locations=[{"path": "src/B.kt", "start": 41, "end": 41}])
        done = self.run_eval("--check")
        self.assertEqual(done.returncode, 1)
        named = [line.split(":", 1)[0] for line in done.stderr.splitlines()]
        self.assertEqual(named, [f"{name}.json" for name in ("missing", "no-file", "outside", "past-end", "unreachable", "untouched")])

    def test_fails_without_cases(self):
        self.assert_fails_without_calls(self.run_eval("--check"), "사례")

    def test_fails_without_origin_main(self):
        self.case()
        with Repo() as repo:
            self.assert_fails_without_calls(self.run_eval("--check", "--repo-dir", str(repo.root)), "origin/main")


if __name__ == "__main__":
    unittest.main()
