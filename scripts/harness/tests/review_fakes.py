"""검토 봇 테스트가 함께 쓰는 GitHub 대역, 봇의 결과, 커밋과 diff."""

from __future__ import annotations

import json
import re

import helpers  # noqa: F401  scripts/harness를 import 경로에 넣는다
import github_api
from review_bot.stage1 import STAGE1_MARKER
from review_bot.state import find_previous_summary

AUTHOR = "writer"
HEAD = "abc1234def".ljust(40, "0")
BASE = "ba5e".ljust(40, "0")  # 1단 회차의 base
INLINE = "https://github.com/o/r/pull/1#discussion_r"
KEY_LINE = re.compile(r"\n\n<!-- pr-review-finding [0-9a-f]{16}-R[0-9]+-[0-9]+ -->\Z")
PATCH = (
    "diff --git a/src/A.kt b/src/A.kt\n--- a/src/A.kt\n+++ b/src/A.kt\n@@ -1 +1 @@\n-a\n+b\n"
    "diff --git a/other/B.kt b/other/B.kt\n--- a/other/B.kt\n+++ b/other/B.kt\n@@ -1 +1 @@\n-a\n+b\n"
)


def finding(grade="P1", path="src/A.kt", line=3, title="결함", when="", why=""):
    return {"grade": grade, "path": path, "line": line, "title": title, "when": when, "why": why, "rule": "", "kind": ""}


def result(findings=(), previous=(), questions=(), unverified=()):
    return {
        "findings": list(findings),
        "pre_existing": [],
        "previous": list(previous),
        "questions": list(questions),
        "reviewed": "diff 전체",
        "unverified": list(unverified),
    }


def comment(comment_id, login, body):
    return {"id": comment_id, "user": {"login": login}, "body": body, "created_at": "2026-12-10T00:00:00Z"}


def stage1_comment(*ends, login=AUTHOR, comment_id=800, newline="\n"):
    """검토 끝 커밋마다 회차 줄이 하나씩 있는 1단 결과 코멘트."""
    rounds = [f"- round={i} base={BASE} end={end} verdict=통과" for i, end in enumerate(ends, 1)]
    return comment(comment_id, login, newline.join([STAGE1_MARKER, "남은 P2 0건", *rounds, ""]))


class FakeGh:
    """github_api.gh 자리에 끼운다. PR 정보, 일반 코멘트, diff를 돌려주고 쓴 요약을 코멘트 목록에 반영한다.

    단 인라인 코멘트는 inlines에 남는다. inline_bodies는 끝의 키를 뺀 글이다. summary_fails를 켜면 요약 쓰기가 실패한다.
    inline_response를 주면 인라인 코멘트를 단 요청에 그 글로 답한다.
    trees는 커밋의 내용 해시이고, 적지 않은 커밋은 자기 SHA를 내용 해시로 쓴다.
    ranges는 1단 대조가 견주는 범위(`<BASE나 PR의 base>...<끝>`)의 diff다. 적지 않은 범위의 diff는 끝 커밋마다 다르다.
    history는 PR의 커밋과 부모다. 주지 않으면 PR의 커밋은 head 하나이고 1단 결과 코멘트가 그 커밋을 덮는다.
    """

    def __init__(self, head=HEAD, comments=(), diff=PATCH, compared=None, inline=True, history=None):
        self.info = {
            "head": {"sha": head}, "user": {"login": AUTHOR}, "title": "제목", "body": "본문",
            "base": {"ref": "main"}, "changed_files": 3, "additions": 10, "deletions": 5, "commits": 1 if history is None else len(history),
        }
        self.history = history
        self.commits_fail = False
        self.trees = {}
        self.tree_fails = False
        self.ranges = {}
        self.ranges_fail = False
        self.comments = list(comments)
        self.diff = diff
        self.compared = diff if compared is None else compared
        self.diff_requests = 0
        self.inline = inline
        self.inline_paths = []
        self.inline_bodies = []
        self.inlines = []
        self.inline_response = None
        self.summary_fails = False
        self.writes = 0
        self.paths = []

    def __call__(self, *args, stdin=None, check=True):
        path = args[0]
        self.paths.append(path)
        if "-X" in args:
            payload = json.loads(stdin)
            body = payload["body"]
            if "/pulls/" in path:
                self.inline_paths.append(payload["path"])
                self.inline_bodies.append(KEY_LINE.sub("", body))
                if not self.inline:
                    raise RuntimeError("gh api 실패: 인라인\n::error::둘째 ##[error]줄")
                self.inlines.append({**comment(len(self.inline_paths), github_api.BOT_LOGIN, body), "html_url": f"{INLINE}{len(self.inline_paths)}"})
                return json.dumps(self.inlines[-1]) if self.inline_response is None else self.inline_response
            if self.summary_fails:
                raise RuntimeError("gh api 실패: 요약")
            if "/issues/comments/" in path:
                target = int(path.rsplit("/", 1)[1])
                next(c for c in self.comments if c["id"] == target)["body"] = body
                self.writes += 1
            elif "/issues/" in path:
                self.comments.append(comment(900 + len(self.comments), github_api.BOT_LOGIN, body))
                self.writes += 1
            return "{}"
        if "Accept: application/vnd.github.diff" in args:
            self.diff_requests += 1
            if "/compare/" not in path:
                return self.diff
            commits = path.split("/compare/")[1]
            if commits.split("...")[0] not in (BASE, self.info["base"]["ref"]):
                return self.compared
            if self.ranges_fail:
                raise RuntimeError("gh api 실패: 비밀 응답")
            return self.ranges.get(commits) or PATCH.replace("+b", f"+{commits.split('...')[1]}")
        if path.endswith("/commits"):
            if self.commits_fail:
                raise RuntimeError("gh api 실패: 비밀 응답")
            history = {self.info["head"]["sha"]: []} if self.history is None else self.history
            return "\n".join(json.dumps({"sha": sha, "parents": parents, "tree": self.trees.get(sha, sha)}) for sha, parents in history.items())
        if "/git/commits/" in path:
            if self.tree_fails:
                raise RuntimeError("gh api 실패: 비밀 응답")
            sha = path.rsplit("/", 1)[1]
            return self.trees.get(sha, sha) + "\n"
        if path.endswith("/comments") and "/pulls/" in path:
            return "\n".join(json.dumps(c) for c in self.inlines)
        if path.endswith("/comments"):
            covering = [stage1_comment(self.info["head"]["sha"])] if self.history is None else []
            return "\n".join(json.dumps(c) for c in self.comments + covering)
        return json.dumps(self.info)

    def summary(self):
        return find_previous_summary(self.comments)["body"]
