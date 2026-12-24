"""push 전 gate가 1단 리뷰와 실행 검증의 note가 모자란 커밋을 막는지 검사한다."""

from __future__ import annotations

import importlib.util
import os
import subprocess
import sys
import unittest

import install_hooks
from helpers import SCRIPTS_DIR, Repo, git, head, sh

GATE = SCRIPTS_DIR / "githooks" / "review_gate.py"
ZERO = "0" * 40


def stage1(verdict: str = "통과", number: int = 1, base: str = "a" * 40, end: str = "b" * 40) -> str:
    return f"stage1: {verdict} round={number} base={base} end={end}"


STAGE1 = stage1()  # 저장소에 없는 커밋을 적은 기록


def head_of_main(repo) -> str:
    return git("rev-parse", "main", cwd=repo.root).strip()


def load_gate():
    spec = importlib.util.spec_from_file_location("review_gate", GATE)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


review_gate = load_gate()


class GateRepo(Repo):
    """origin이 있고 main을 올려 둔 저장소"""

    def __init__(self):
        super().__init__()
        git("init", "-q", "--bare", str(self.dir / "origin.git"), cwd=self.dir)
        git("remote", "add", "origin", str(self.dir / "origin.git"), cwd=self.root)
        self.publish("main")
        git("switch", "-q", "-c", "feat/x", cwd=self.root)

    def publish(self, branch: str) -> None:
        git("push", "-q", "origin", branch, cwd=self.root)

    def change(self, rel: str, text: str = "x\n") -> str:
        self.write(rel, text)
        return self.commit(f"change {rel}")

    def note(self, sha: str, *lines: str) -> None:
        git("notes", "--ref=kachi-review", "add", "-f", "-m", "\n".join(lines), sha, cwd=self.root)

    def gate(self, *refs: tuple[str, str, str]) -> subprocess.CompletedProcess:
        """refs는 (로컬 sha, 원격 ref, 원격 sha)다. 없으면 새 브랜치 feat/x를 올린다."""
        refs = refs or ((head(self), "refs/heads/feat/x", ZERO),)
        lines = "".join(f"refs/heads/local {local} {ref} {remote}\n" for local, ref, remote in refs)
        return subprocess.run(
            [sys.executable, str(GATE)], cwd=str(self.root), input=lines, capture_output=True, encoding="utf-8"
        )

    def log_lines(self) -> list[str]:
        path = self.root / ".git" / "kachi-review" / "gate.log"
        return path.read_text().splitlines() if path.exists() else []


class GateTest(unittest.TestCase):
    def setUp(self):
        self.repo = GateRepo()
        self.addCleanup(self.repo.cleanup)

    def assert_blocked(self, result, *fragments):
        self.assertEqual(result.returncode, 1, result.stderr)
        self.assertTrue(result.stderr.startswith("review-gate:"), result.stderr)
        for fragment in fragments:
            self.assertIn(fragment, result.stderr)

    def assert_passed(self, result):
        self.assertEqual(result.returncode, 0, result.stderr)


class PushRangeTests(GateTest):
    def test_new_branch_checks_only_commits_missing_from_origin(self):
        first, second = self.repo.change("docs/a.md"), self.repo.change("docs/b.md")
        self.repo.note(first, STAGE1)
        result = self.repo.gate()
        self.assert_blocked(result, second, "stage1:")
        self.assertNotIn(first, result.stderr)
        self.repo.note(second, STAGE1)
        self.assert_passed(self.repo.gate())

    def test_branch_deletion_and_tag_are_not_checked(self):
        sha = self.repo.change("docs/a.md")
        self.assert_passed(self.repo.gate((ZERO, "refs/heads/feat/x", sha), (sha, "refs/tags/v1", ZERO)))

    def test_rewritten_branch_checks_the_new_commit(self):
        old = self.repo.change("docs/a.md")
        self.repo.note(old, STAGE1)
        self.repo.publish("feat/x")
        self.repo.write("docs/a.md", "y\n")
        git("add", "-A", cwd=self.repo.root)
        git("commit", "-q", "--amend", "-m", "amended", cwd=self.repo.root)
        self.assert_blocked(self.repo.gate((head(self.repo), "refs/heads/feat/x", old)), head(self.repo))

    def test_merge_of_main_checks_only_the_merge_commit(self):
        mine = self.repo.change("docs/a.md")
        self.repo.note(mine, STAGE1)
        git("switch", "-q", "main", cwd=self.repo.root)
        theirs = self.repo.change("story-service/A.kt")
        self.repo.publish("main")
        git("switch", "-q", "feat/x", cwd=self.repo.root)
        git("merge", "-q", "--no-ff", "-m", "merge main", "main", cwd=self.repo.root)
        merge = head(self.repo)
        result = self.repo.gate()
        self.assert_blocked(result, merge, "verify: service pass")
        self.assertNotIn(theirs, result.stderr)
        self.repo.note(merge, STAGE1, "verify: service pass")
        self.assert_passed(self.repo.gate())


class UnchangedMergeTests(GateTest):
    """앞 PR이 squash로 병합된 main을 위 PR의 브랜치에 병합한다. 커밋은 병합 커밋 말고 모두 1단 기록이 있다."""

    def setUp(self):
        super().setUp()
        self.front = self.repo.change("docs/a.md")
        self.repo.note(self.front, STAGE1)
        self.repo.note(self.repo.change("docs/b.md"), STAGE1)

    def squash_front(self, publish: bool = True) -> None:
        """main에 앞 PR의 내용을 커밋 하나로 넣는다."""
        git("switch", "-q", "main", cwd=self.repo.root)
        git("merge", "-q", "--squash", self.front, cwd=self.repo.root)
        self.repo.commit("squash")
        if publish:
            self.repo.publish("main")
        git("switch", "-q", "feat/x", cwd=self.repo.root)

    def merge_main(self, *options: str) -> str:
        git("merge", "-q", "-s", "ours", "--no-ff", "-m", "merge main", *options, "main", cwd=self.repo.root)
        return head(self.repo)

    def test_merge_that_changes_nothing_needs_no_note(self):
        self.squash_front()
        self.merge_main()
        self.assert_passed(self.repo.gate())

    def test_commit_with_one_parent_needs_a_note(self):
        self.squash_front()
        git("commit", "-q", "--allow-empty", "-m", "empty", cwd=self.repo.root)
        self.assert_blocked(self.repo.gate(), head(self.repo), "stage1:")

    def test_merge_of_a_commit_outside_origin_main_needs_a_note(self):
        self.squash_front(publish=False)
        self.repo.note(git("rev-parse", "main", cwd=self.repo.root).strip(), STAGE1)
        self.assert_blocked(self.repo.gate((self.merge_main(), "refs/heads/feat/x", ZERO)), head(self.repo), "stage1:")

    def test_merge_that_changes_the_branch_needs_a_note(self):
        self.squash_front()
        git("merge", "-q", "-s", "ours", "--no-ff", "--no-commit", "main", cwd=self.repo.root)
        merge = self.repo.change("docs/c.md")
        self.assert_blocked(self.repo.gate(), merge, "stage1:")

    def test_main_with_another_change_needs_a_note(self):
        self.squash_front()
        git("switch", "-q", "main", cwd=self.repo.root)
        self.repo.change("docs/other.md")
        self.repo.publish("main")
        git("switch", "-q", "feat/x", cwd=self.repo.root)
        self.assert_blocked(self.repo.gate((self.merge_main(), "refs/heads/feat/x", ZERO)), head(self.repo), "stage1:")

    def test_front_commit_without_a_review_does_not_exempt_the_merge(self):
        git("notes", "--ref=kachi-review", "remove", self.front, cwd=self.repo.root)
        self.repo.publish("feat/x")
        self.squash_front()
        self.assert_blocked(self.repo.gate((self.merge_main(), "refs/heads/feat/x", ZERO)), head(self.repo), "stage1:")

    def test_repository_without_origin_main_exempts_nothing(self):
        self.repo.publish("feat/x")
        self.squash_front()
        merge = self.merge_main()
        git("update-ref", "-d", "refs/remotes/origin/main", cwd=self.repo.root)
        self.assert_blocked(self.repo.gate(), merge, "stage1:")


class CarriedReviewTests(GateTest):
    """1단이 본 커밋을 새 main 위로 옮긴다. first는 1회차가 본 커밋, fix는 2회차가 본 수정 커밋이다."""

    DOC = "docs/a.md"
    LINES = [f"{number}\n" for number in range(1, 13)]

    def setUp(self):
        super().setUp()
        git("switch", "-q", "main", cwd=self.repo.root)
        self.base = self.repo.change(self.DOC, "".join(self.LINES))
        self.repo.publish("main")
        git("switch", "-q", "-C", "feat/x", cwd=self.repo.root)
        self.first = self.edit(2, "bug\n")
        self.fix = self.edit(11, "fix\n")

    def edit(self, number: int, line: str) -> str:
        """문서의 number번째 줄을 바꿔 커밋한다."""
        lines = (self.repo.root / self.DOC).read_text().splitlines(keepends=True)
        lines[number - 1] = line
        return self.repo.change(self.DOC, "".join(lines))

    def review(self, number: int, verdict: str, *shas: str, base: str = "") -> None:
        """회차 하나를 shas의 note에 적는다. 마지막 커밋이 검토 끝 커밋이다."""
        for sha in shas:
            self.repo.note(sha, stage1(verdict, number, base or self.base, shas[-1]))

    def advance_main(self, rel: str = "docs/other.md", text: str = "x\n") -> None:
        git("switch", "-q", "main", cwd=self.repo.root)
        self.repo.change(rel, text)
        self.repo.publish("main")

    def move(self, *shas: str) -> list[str]:
        """feat/x를 main에서 다시 만들고 커밋을 차례로 옮긴다. 옮긴 커밋을 돌려준다."""
        git("switch", "-q", "-C", "feat/x", "main", cwd=self.repo.root)
        moved = []
        for sha in shas:
            git("cherry-pick", "--allow-empty", sha, cwd=self.repo.root)
            moved.append(head(self.repo))
        return moved

    def merge_main(self) -> str:
        git("switch", "-q", "feat/x", cwd=self.repo.root)
        git("merge", "-q", "--no-edit", "main", cwd=self.repo.root)
        return head(self.repo)

    def carry(self, end: str, base: str = "origin/main") -> subprocess.CompletedProcess:
        return subprocess.run(
            [sys.executable, str(GATE), "carry", end, base], cwd=str(self.repo.root), capture_output=True, encoding="utf-8"
        )

    def assert_carried(self, result, moved: str):
        self.assertEqual((result.returncode, result.stdout), (0, f"{moved}\n"), result.stderr)

    def assert_refused(self, result, reason: str):
        self.assertEqual((result.returncode, result.stdout), (1, ""), result.stderr)
        self.assertIn(reason, result.stderr)

    def note_of(self, sha: str) -> list[str]:
        return git("notes", "--ref=kachi-review", "show", sha, cwd=self.repo.root).split("\n")

    def test_moved_range_with_the_same_diff_is_carried(self):
        self.review(1, "수정 필요", self.first)
        self.review(2, "통과", self.fix)
        self.advance_main()
        first, fix = self.move(self.first, self.fix)
        self.assert_blocked(self.repo.gate(), first, fix, "stage1:")
        self.assert_carried(self.carry(self.fix), fix)
        self.assertIn(stage1("통과", 2, head_of_main(self.repo), fix), self.note_of(first))
        self.assert_passed(self.repo.gate())

    def test_round_added_on_top_of_carried_commits_passes(self):
        self.review(1, "통과", self.first, self.fix)
        self.advance_main()
        fix = self.move(self.first, self.fix)[-1]
        self.assert_carried(self.carry(self.fix), fix)
        last = self.edit(6, "last\n")
        self.assert_blocked(self.repo.gate(), last)
        self.review(2, "통과", last, base=head_of_main(self.repo))
        self.assert_passed(self.repo.gate())

    def test_carried_round_is_carried_again(self):
        self.review(1, "통과", self.first, self.fix)
        self.advance_main()
        moved = self.move(self.first, self.fix)
        self.assert_carried(self.carry(self.fix), moved[-1])
        self.advance_main(text="y\n")
        again = self.move(*moved)
        self.assert_carried(self.carry(moved[-1]), again[-1])
        self.assert_passed(self.repo.gate())

    def test_round_that_reverted_an_earlier_commit_is_carried(self):
        self.review(1, "수정 필요", self.first, self.fix)
        reverted = self.edit(11, "11\n")
        self.review(2, "통과", reverted)
        self.advance_main()
        moved = self.move(self.first, self.fix, reverted)
        self.assert_carried(self.carry(reverted), moved[-1])
        self.assert_passed(self.repo.gate())

    def test_merge_of_main_that_keeps_the_diff_is_carried(self):
        self.review(1, "통과", self.first, self.fix)
        before = self.note_of(self.first)
        self.advance_main()
        merge = self.merge_main()
        self.assert_carried(self.carry(self.fix), merge)
        self.assertEqual(self.note_of(self.first), before)
        self.assert_passed(self.repo.gate())

    def test_lines_added_above_the_change_do_not_matter(self):
        # 2번 줄의 문맥은 파일의 첫 줄부터라 위에 줄이 더해지면 달라진다. 11번 줄만 바꾼 범위로 본다
        only_fix = self.move(self.fix)[0]
        self.review(1, "통과", only_fix)
        self.advance_main(self.DOC, "0\n" + "".join(self.LINES))
        moved = self.move(only_fix)[0]
        self.assert_carried(self.carry(only_fix), moved)
        self.assert_passed(self.repo.gate())

    def test_rebase_that_dropped_the_fix_is_refused(self):
        self.review(1, "수정 필요", self.first)
        self.review(2, "통과", self.fix)
        self.advance_main()
        moved = self.move(self.first)[0]
        self.assert_refused(self.carry(self.fix), "변경 내용이 같은 범위가 없음")
        self.assert_refused(self.carry(self.first), "수정 필요")
        self.assert_blocked(self.repo.gate(), moved, "stage1:")

    def test_rebase_that_dropped_a_fix_made_after_a_pass_is_refused(self):
        self.review(1, "통과", self.first)
        self.review(2, "통과", self.fix)
        self.advance_main()
        moved = self.move(self.first)[0]
        self.assert_refused(self.carry(self.fix), "변경 내용이 같은 범위가 없음")
        self.assert_refused(self.carry(self.first), "뒤에 돈 회차가 있음")
        self.assert_blocked(self.repo.gate(), moved, "stage1:")

    def test_fix_is_not_forgotten_after_the_branch_moved_once(self):
        self.review(1, "통과", self.first)
        self.advance_main()
        first = self.move(self.first)[0]
        self.assert_carried(self.carry(self.first), first)
        self.review(2, "통과", self.edit(11, "fix\n"), base=head_of_main(self.repo))
        self.advance_main(text="y\n")
        self.move(first)
        self.assert_refused(self.carry(first), "뒤에 돈 회차가 있음")

    def test_round_that_did_not_pass_is_refused(self):
        for verdict in ("수정 필요", "차단"):
            with self.subTest(verdict=verdict):
                self.review(1, verdict, self.first, self.fix)
                self.advance_main(text=verdict)
                self.move(self.first, self.fix)
                self.assert_refused(self.carry(self.fix), verdict)

    def test_commit_where_no_round_ended_is_refused(self):
        self.review(1, "통과", self.first, self.fix)
        self.advance_main()
        self.move(self.first, self.fix)
        self.assert_refused(self.carry(self.first), "끝난 회차의 note가 없음")

    def test_round_without_a_diff_is_refused(self):
        self.edit(11, "11\n")
        empty = self.edit(2, "2\n")
        self.review(1, "통과", empty)
        self.assert_refused(self.carry(empty), "바뀐 것이 없음")

    def test_changed_context_is_refused(self):
        self.review(1, "통과", self.first, self.fix)
        self.advance_main(self.DOC, "".join(self.LINES).replace("4\n", "four\n"))
        self.move(self.first, self.fix)
        self.assert_refused(self.carry(self.fix), "변경 내용이 같은 범위가 없음")

    def test_line_ending_is_part_of_the_diff(self):
        self.review(1, "통과", self.first, self.fix)
        self.advance_main(self.DOC, "".join(self.LINES).replace("\n", "\r\n"))
        git("switch", "-q", "-C", "feat/x", cwd=self.repo.root)
        crlf = "".join(self.LINES).replace("2\n", "bug\n", 1).replace("11\n", "fix\n").replace("\n", "\r\n")
        self.repo.change(self.DOC, crlf)
        self.assert_refused(self.carry(self.fix), "변경 내용이 같은 범위가 없음")

    def test_commit_added_to_the_moved_range_needs_a_note(self):
        self.review(1, "통과", self.first, self.fix)
        self.advance_main()
        moved = self.move(self.first, self.fix)
        added = self.repo.change("docs/new.md")
        self.assert_carried(self.carry(self.fix), moved[-1])
        result = self.repo.gate()
        self.assert_blocked(result, added)
        for sha in moved:
            self.assertNotIn(sha, result.stderr)

    def test_range_above_another_branch_does_not_cover_the_branch_below(self):
        self.review(1, "통과", self.fix, base=self.first)
        self.advance_main()
        below, above = self.move(self.first, self.fix)
        self.assert_carried(self.carry(self.fix, below), above)
        result = self.repo.gate()
        self.assert_blocked(result, below)
        self.assertNotIn(above, result.stderr)

    def test_later_round_of_a_branch_stacked_above_does_not_block_the_branch_below(self):
        self.review(1, "통과", self.first)
        self.review(2, "통과", self.fix, base=self.first)
        self.advance_main()
        below = self.move(self.first)[0]
        self.assert_carried(self.carry(self.first), below)

    def test_verify_lines_are_not_carried_and_written_ones_are_kept(self):
        script = self.repo.change("scripts/x.py")
        for sha in (self.first, self.fix, script):
            self.repo.note(sha, stage1("통과", 1, self.base, script), "verify: harness pass")
        self.advance_main()
        moved = self.move(self.first, self.fix, script)[-1]
        self.assert_carried(self.carry(script), moved)
        self.assert_blocked(self.repo.gate(), moved, "verify: harness pass")
        self.repo.note(moved, "verify: harness pass")
        self.assert_carried(self.carry(script), moved)
        self.assert_passed(self.repo.gate())


class NoteTests(GateTest):
    def test_docs_commit_needs_no_verify_line(self):
        self.repo.note(self.repo.change("docs/a.md"), STAGE1)
        self.assert_passed(self.repo.gate())

    def test_service_commit_needs_its_verify_line(self):
        sha = self.repo.change("story-service/A.kt")
        for lines in ((STAGE1,), (STAGE1, "verify: service fail"), (STAGE1, "verify: harness pass")):
            with self.subTest(lines=lines):
                self.repo.note(sha, *lines)
                result = self.repo.gate()
                self.assert_blocked(result, sha, "verify: service pass")
                self.assertNotIn("stage1:", result.stderr)
        self.repo.note(sha, STAGE1, "verify: service pass")
        self.assert_passed(self.repo.gate())

    def test_harness_commit_needs_its_verify_line(self):
        sha = self.repo.change("scripts/harness/x.py")
        self.repo.note(sha, STAGE1)
        self.assert_blocked(self.repo.gate(), "verify: harness pass")
        self.repo.note(sha, STAGE1, "verify: harness pass")
        self.assert_passed(self.repo.gate())

    def test_verdict_does_not_block(self):
        self.repo.note(self.repo.change("docs/a.md"), stage1("차단", 2))
        self.assert_passed(self.repo.gate())

    def test_line_in_another_form_is_not_a_review(self):
        sha = self.repo.change("docs/a.md")
        for line in (f"stage1: 통과 round=1 end={sha}", STAGE1.replace("통과", "보류"), STAGE1[:-1], STAGE1 + " x"):
            with self.subTest(line=line):
                self.repo.note(sha, line)
                self.assert_blocked(self.repo.gate(), sha, "stage1:")


class ClassifyTests(unittest.TestCase):
    def test_paths(self):
        cases = {
            "notification-core/REVIEW.md": "none", "REVIEW.md": "none", "AGENTS.md": "none",
            "infra/docker-compose.yml": "service", "build.gradle.kts": "service", "harness.json": "harness",
            ".agents/skills/verify/SKILL.md": "harness", "scripts/harness/README.md": "harness",
        }
        for path, expected in cases.items():
            with self.subTest(path=path):
                self.assertEqual(review_gate.classify(path), expected)


class RequirementsTests(GateTest):
    def requirements(self, commits: str) -> list[str]:
        result = sh([sys.executable, str(GATE), "requirements", commits], self.repo.root)
        self.assertEqual(result.returncode, 0, result.stderr)
        return result.stdout.splitlines()

    def test_range_is_the_union_of_its_commits(self):
        self.assertEqual(self.requirements("origin/main..HEAD"), ["none"])
        self.repo.change("docs/한글.md")
        self.assertEqual(self.requirements("origin/main..HEAD"), ["none"])
        self.repo.change("scripts/harness/x.py")
        self.assertEqual(self.requirements("origin/main..HEAD"), ["harness"])
        self.repo.change("story-service/A.kt")
        self.assertEqual(self.requirements("origin/main..HEAD"), ["service", "harness"])

    def test_file_moved_out_of_a_service_still_needs_service(self):
        self.repo.change("story-service/A.kt", "line\n" * 20)
        git("mv", "story-service/A.kt", "docs/A.md", cwd=self.repo.root)
        self.repo.commit("move")
        self.assertEqual(self.requirements("HEAD~1..HEAD"), ["service"])

    def test_root_commit_is_compared_with_the_empty_tree(self):
        git("checkout", "-q", "--orphan", "fresh", cwd=self.repo.root)
        self.repo.commit("root")
        self.assertEqual(self.requirements("HEAD"), ["service", "harness"])

    def test_merged_local_branch_counts_every_commit_the_gate_checks(self):
        git("switch", "-q", "-c", "side", cwd=self.repo.root)
        self.repo.change("story-service/A.kt")
        git("rm", "-q", "story-service/A.kt", cwd=self.repo.root)
        self.repo.change("scripts/x.py")
        git("switch", "-q", "feat/x", cwd=self.repo.root)
        git("merge", "-q", "--no-ff", "-m", "merge side", "side", cwd=self.repo.root)
        self.assertEqual(self.requirements("origin/main..HEAD"), ["service", "harness"])

    def test_commits_brought_by_merging_main_are_not_counted(self):
        start = self.repo.change("docs/a.md")
        git("switch", "-q", "main", cwd=self.repo.root)
        self.repo.change("story-service/A.kt")
        git("rm", "-q", "story-service/A.kt", cwd=self.repo.root)
        self.repo.change("scripts/x.py")
        self.repo.publish("main")
        git("switch", "-q", "feat/x", cwd=self.repo.root)
        git("merge", "-q", "--no-ff", "-m", "merge main", "main", cwd=self.repo.root)
        self.assertEqual(self.requirements(f"{start}..HEAD"), ["harness"])

    def test_unknown_range_fails(self):
        result = sh([sys.executable, str(GATE), "requirements", "nope..HEAD"], self.repo.root)
        self.assertEqual(result.returncode, 1)
        self.assertIn("review-gate:", result.stderr)


class ModeTests(GateTest):
    def setUp(self):
        super().setUp()
        self.repo.change("docs/a.md")

    def set_mode(self, value: str) -> None:
        git("config", "--local", "kachi.reviewGate", value, cwd=self.repo.root)

    def test_enforce_is_the_default_and_logs_the_blocked_push(self):
        self.assert_blocked(self.repo.gate())
        self.assertRegex(self.repo.log_lines()[0], r"^\S+ enforce 1$")

    def test_unknown_value_is_enforce(self):
        self.set_mode("maybe")
        self.assert_blocked(self.repo.gate())

    def test_observe_passes_and_logs(self):
        self.set_mode("observe")
        result = self.repo.gate()
        self.assert_passed(result)
        self.assertIn("review-gate:", result.stderr)
        self.assertRegex(self.repo.log_lines()[0], r"^\S+ observe 1$")

    def test_off_checks_nothing(self):
        self.set_mode("off")
        result = self.repo.gate()
        self.assert_passed(result)
        self.assertEqual((result.stderr, self.repo.log_lines()), ("", []))


class InstalledHookTests(unittest.TestCase):
    """설치된 pre-push를 실제 push로 부른다."""

    def setUp(self):
        self.repo = GateRepo()
        self.addCleanup(self.repo.cleanup)
        for name in ("check_docs.py", "verify.py"):
            self.repo.write(f"scripts/harness/{name}", "")
        self.repo.commit("stubs")
        git("switch", "-q", "main", cwd=self.repo.root)
        git("merge", "-q", "feat/x", cwd=self.repo.root)
        self.repo.publish("main")
        git("switch", "-q", "feat/x", cwd=self.repo.root)
        result = self.repo.run_script("install_hooks.py")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.gate = install_hooks.hooks_dir(self.repo.root) / "review_gate.py"

    def push(self, *options: str) -> subprocess.CompletedProcess:
        return sh(["git", *options, "push", "origin", "feat/x"], self.repo.root)

    def test_gate_is_copied_as_executable_and_removed(self):
        self.assertTrue(os.access(self.gate, os.X_OK))
        self.assertEqual(self.gate.read_bytes(), GATE.read_bytes())
        self.assertEqual(self.repo.run_script("install_hooks.py", "--uninstall").returncode, 0)
        self.assertFalse(self.gate.exists())

    def test_push_runs_the_installed_copy(self):
        """이 저장소의 작업 트리에는 gate 파일이 없다. 작업 트리의 사본을 부르면 여기서 실패한다."""
        sha = self.repo.change("docs/a.md")
        result = self.push()
        self.assertNotEqual(result.returncode, 0)
        self.assertIn(f"review-gate:   {sha}", result.stderr)
        self.repo.note(sha, STAGE1)
        result = self.push()
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_command_line_config_does_not_turn_the_gate_off(self):
        self.repo.change("docs/a.md")
        self.assertNotEqual(self.push("-c", "kachi.reviewGate=off").returncode, 0)


if __name__ == "__main__":
    unittest.main()
