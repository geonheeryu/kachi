from __future__ import annotations

import contextlib
import io
import json
import re
import unittest
from unittest import mock

import helpers  # noqa: F401  scripts/harness를 import 경로에 넣는다
import github_api
import review_stats
from review_bot.state import MARKER, hidden_state

AUTHOR = "author"
HEAD = "a" * 40
EMPTY_P0 = "P0: 게시 0 · 해결 0 · 소명 0 · 남음 0 · 반영률 -"
EMPTY_P1 = "P1: 게시 0 · 해결 0 · 소명 0 · 남음 0 · 반영률 -"


def finding(number, status, grade="P1"):
    left = {} if status == "해결됨" else {"title": "제목", "when": "조건", "why": "원인", "by": ["bug"], "open_at": HEAD}
    return {"id": number, "grade": grade, "path": "src/A.kt", "line": 1, "status": status, **left}


def comment(body, login=AUTHOR):
    return {"user": {"login": login}, "body": body}


def summary(*findings, login=github_api.BOT_LOGIN, **extra):
    state = {
        "round": 1, "version": "0" * 16, "sha": HEAD, "verdict": "통과", "seen": 0, "findings": list(findings),
        "pre_existing": [], "counts": {}, "rejected": [], "stage1": {"unreviewed": [], "failed": ""}, **extra,
    }
    return comment(f"{MARKER}\n{hidden_state(state)}\n", login)


def pull(number, merged_at="2026-12-10T00:00:00Z", base="main", head="feature", sha=HEAD):
    return {
        "number": number, "merged_at": merged_at, "base": {"ref": base}, "head": {"ref": head, "sha": sha}, "user": {"login": AUTHOR},
    }


class FakeGh:
    """github_api.gh 자리에 끼운다. --paginate가 없으면 목록의 첫 쪽만 준다. comments에 없는 PR은 읽기에 실패한다."""

    def __init__(self, pages, comments):
        self.pages = pages
        self.comments = comments

    def __call__(self, path, *args):
        if path.startswith("repos/o/r/pulls?"):
            if self.pages is None:
                raise RuntimeError("gh api 실패: 목록")
            pages = self.pages if "--paginate" in args else self.pages[:1]
            return "\n".join(json.dumps(item) for page in pages for item in page)
        number = int(re.fullmatch(r"repos/o/r/issues/([0-9]+)/comments", path)[1])
        if number not in self.comments:
            raise RuntimeError("gh api 실패: 코멘트")
        return "\n".join(json.dumps(item) for item in self.comments[number])


def run(pages, comments, since="2026-12-01"):
    out, err = io.StringIO(), io.StringIO()
    with mock.patch.object(github_api, "gh", FakeGh(pages, comments)), contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
        code = review_stats.main(["--repo", "o/r", "--since", since])
    return code, out.getvalue().splitlines(), err.getvalue()


class TotalTests(unittest.TestCase):
    def test_sums_grades_and_statuses_over_pulls(self):
        first = [
            summary(
                finding("R1-1", "해결됨", "P0"), finding("R1-2", "남음", "P0"), finding("R1-3", "해결됨"), finding("R1-4", "해결됨"),
                finding("R1-5", "해결됨"), finding("R2-1", "소명됨"),
            ),
            comment("R1-3: 고쳤으나 결함 아님. 호출하는 곳이 없다.\nR2-1: 의도. docs/개발가이드.md 어댑터 관례."),
        ]
        second = [
            summary(finding("R1-1", "해결됨"), finding("R1-2", "해결됨"), finding("R1-3", "해결됨"), finding("R1-4", "소명됨")),
            comment("R1-4: 틀림. src/A.kt:3에서 검사한다."),
        ]
        code, lines, _ = run([[pull(1), pull(2)]], {1: first, 2: second})
        self.assertEqual(code, 0)
        self.assertEqual(lines, [
            "2026-12-01(UTC)부터 병합된 PR 2개 · 집계 2개",
            "세지 않은 PR: 실험 0 · 상태를 읽지 못함 0 · 미완료 0 · 요청 실패 0",
            "P0: 게시 2 · 해결 1 · 소명 0 · 남음 1 · 반영률 1/2(50%)",
            "P1: 게시 8 · 해결 6(고쳤으나 결함 아님 1) · 소명 2(의도 1 · 틀림 1) · 남음 0 · 반영률 5/8(63%)",
        ])

    def test_nothing_posted_has_no_rate(self):
        code, lines, _ = run([[pull(1)]], {1: [summary()]})
        self.assertEqual(code, 0)
        self.assertEqual(lines[0], "2026-12-01(UTC)부터 병합된 PR 1개 · 집계 1개")
        self.assertEqual(lines[2:], [EMPTY_P0, EMPTY_P1])

    def test_reads_every_page_of_the_listing(self):
        body = [summary(finding("R1-1", "해결됨"))]
        code, lines, _ = run([[pull(2)], [pull(1)]], {1: body, 2: body})
        self.assertEqual(code, 0)
        self.assertEqual(lines[3], "P1: 게시 2 · 해결 2 · 소명 0 · 남음 0 · 반영률 2/2(100%)")


class SkippedPullTests(unittest.TestCase):
    def test_skipped_pulls_are_counted_by_reason(self):
        fixed = finding("R1-1", "해결됨")
        old_shape = summary(fixed, version=None)
        unfinished = summary(finding("R1-1", "남음"), incomplete={"sha": "b" * 40, "reason": "까닭"})
        pulls = [pull(1, base="exp/base"), pull(2, head="exp/head"), pull(3), pull(4), pull(5), pull(6), pull(7, sha="b" * 40)]
        comments = {
            1: [summary(fixed)], 2: [summary(fixed)], 3: [comment("요약 없음")], 4: [old_shape], 5: [summary(fixed, login="someone")],
            6: [unfinished], 7: [summary(finding("R1-1", "남음"))],
        }
        code, lines, _ = run([pulls], comments)
        self.assertEqual(code, 0)
        self.assertEqual(lines, [
            "2026-12-01(UTC)부터 병합된 PR 7개 · 집계 0개",
            "세지 않은 PR: 실험 2 · 상태를 읽지 못함 3 · 미완료 2 · 요청 실패 0",
            EMPTY_P0,
            EMPTY_P1,
        ])

    def test_only_pulls_merged_since_the_date_are_read(self):
        pulls = [pull(1, merged_at=None), pull(2, merged_at="2026-11-30T23:59:59Z"), pull(3, merged_at="2026-12-01T00:00:00Z")]
        body = [summary(finding("R1-1", "해결됨"))]
        code, lines, _ = run([pulls], {1: body, 2: body, 3: body})
        self.assertEqual(code, 0)
        self.assertEqual(lines[0], "2026-12-01(UTC)부터 병합된 PR 1개 · 집계 1개")
        self.assertEqual(lines[3], "P1: 게시 1 · 해결 1 · 소명 0 · 남음 0 · 반영률 1/1(100%)")


class FailureTests(unittest.TestCase):
    def test_unreadable_listing_prints_no_total(self):
        code, lines, err = run(None, {})
        self.assertEqual((code, lines), (1, []))
        self.assertIn("gh api 실패: 목록", err)

    def test_unreadable_pull_is_logged_and_the_rest_is_counted(self):
        code, lines, err = run([[pull(7), pull(8)]], {8: [summary(finding("R1-1", "해결됨"))]})
        self.assertEqual(code, 1)
        self.assertIn("PR #7", err)
        self.assertIn("gh api 실패: 코멘트", err)
        self.assertEqual(lines[:2], [
            "2026-12-01(UTC)부터 병합된 PR 2개 · 집계 1개",
            "세지 않은 PR: 실험 0 · 상태를 읽지 못함 0 · 미완료 0 · 요청 실패 1",
        ])
        self.assertEqual(lines[3], "P1: 게시 1 · 해결 1 · 소명 0 · 남음 0 · 반영률 1/1(100%)")


class AnswerTests(unittest.TestCase):
    def p1_line(self, findings, *comments):
        code, lines, _ = run([[pull(1)]], {1: [summary(*findings), *comments]})
        self.assertEqual(code, 0)
        return lines[3]

    def test_resolved_finding_ignores_a_rejected_explanation(self):
        fixed = [finding("R1-1", "해결됨")]
        self.assertEqual(
            self.p1_line(fixed, comment("R1-1: 의도")),
            "P1: 게시 1 · 해결 1 · 소명 0 · 남음 0 · 반영률 1/1(100%)",
        )
        self.assertEqual(
            self.p1_line(fixed, comment("R1-1: 고쳤으나 결함 아님"), comment("R1-1: 의도")),
            "P1: 게시 1 · 해결 1(고쳤으나 결함 아님 1) · 소명 0 · 남음 0 · 반영률 0/1(0%)",
        )

    def test_explained_finding_ignores_the_not_a_defect_line(self):
        explained = [finding("R1-1", "소명됨")]
        self.assertEqual(
            self.p1_line(explained, comment("R1-1: 고쳤으나 결함 아님")),
            "P1: 게시 1 · 해결 0 · 소명 1(사유 없음 1) · 남음 0 · 반영률 0/1(0%)",
        )
        self.assertEqual(
            self.p1_line(explained, comment("R1-1: 무관"), comment("R1-1: 고쳤으나 결함 아님")),
            "P1: 게시 1 · 해결 0 · 소명 1(무관 1) · 남음 0 · 반영률 0/1(0%)",
        )

    def test_open_finding_ignores_every_line(self):
        self.assertEqual(
            self.p1_line([finding("R1-1", "남음")], comment("R1-1: 의도\nR1-1: 고쳤으나 결함 아님")),
            "P1: 게시 1 · 해결 0 · 소명 0 · 남음 1 · 반영률 0/1(0%)",
        )

    def test_line_out_of_form_has_no_reason(self):
        for body in ("R1-1은 의도다", "R1-1: docs/개발가이드.md 어댑터 관례", "R1-1: 의도한 동작이다", "근거는 R1-1: 의도"):
            with self.subTest(body=body):
                self.assertEqual(
                    self.p1_line([finding("R1-1", "소명됨")], comment(body)),
                    "P1: 게시 1 · 해결 0 · 소명 1(사유 없음 1) · 남음 0 · 반영률 0/1(0%)",
                )

    def test_last_line_wins(self):
        explained = [finding("R1-1", "소명됨")]
        expected = "P1: 게시 1 · 해결 0 · 소명 1(틀림 1) · 남음 0 · 반영률 0/1(0%)"
        self.assertEqual(self.p1_line(explained, comment("R1-1: 의도. 근거\r\nR1-1: 틀림\r\n")), expected)
        self.assertEqual(self.p1_line(explained, comment("R1-1: 의도"), comment("R1-1: 틀림. 근거")), expected)

    def test_number_is_matched_whole(self):
        self.assertEqual(
            self.p1_line([finding("R1-1", "소명됨"), finding("R1-12", "소명됨")], comment("R1-12: 의도")),
            "P1: 게시 2 · 해결 0 · 소명 2(의도 1 · 사유 없음 1) · 남음 0 · 반영률 0/2(0%)",
        )

    def test_only_the_author_explains(self):
        self.assertEqual(
            self.p1_line([finding("R1-1", "소명됨")], comment("R1-1: 의도", login="someone")),
            "P1: 게시 1 · 해결 0 · 소명 1(사유 없음 1) · 남음 0 · 반영률 0/1(0%)",
        )


if __name__ == "__main__":
    unittest.main()
