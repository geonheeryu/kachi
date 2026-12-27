from __future__ import annotations

import contextlib
import io
import json
import re
import shlex
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import github_api
import pr_risk
from check_docs import glob_to_regex
from helpers import SCRIPTS_DIR, Repo, git, head
from review_bot.findings import PROTECTED_PATHS, protecting_glob
from review_bot.state import MARKER

RULES_PATH = SCRIPTS_DIR.parents[1] / ".agents" / "pr-risk-rules.json"
CONFIG = pr_risk.load_rules(RULES_PATH)
# PROTECTED_PATHS에서 `*`가 든 패턴에 맞는 경로. `*`가 없는 패턴은 그 자체가 경로다
REPRESENTATIVES = {
    "scripts/harness/review_bot/**": ("scripts/harness/review_bot/findings.py",),
    "scripts/harness/githooks/**": ("scripts/harness/githooks/pre-push", "scripts/harness/githooks/review_gate.py"),
    "**/REVIEW.md": ("REVIEW.md", "notification-core/REVIEW.md"),
}


def changed(name, status="modified", previous=None):
    item = {"filename": name, "status": status}
    if previous:
        item["previous_filename"] = previous
    return item


def tier_of(*files):
    return pr_risk.classify(list(files), CONFIG)["tier"]


def notices_of(*files):
    return pr_risk.classify(list(files), CONFIG)["notices"]


def read_of(*files, same=frozenset()):
    return pr_risk.classify(list(files), CONFIG, same)["read"]


def rules_of(item):
    return {rule["id"] for rule in pr_risk.matched_rules(item, CONFIG["rules"])}


class RuleFileTests(unittest.TestCase):
    def test_rules_use_only_known_keys_and_tiers(self):
        raw = json.loads(RULES_PATH.read_text(encoding="utf-8"))
        self.assertEqual(raw["default"], "medium")
        for rule in raw["rules"]:
            with self.subTest(rule=rule.get("id")):
                self.assertLessEqual(set(rule), {"id", "tier", "reason", "paths", "statuses", "notice", "read"})
                self.assertIn(rule["tier"], pr_risk.TIERS)

    def test_rule_without_required_key_is_rejected(self):
        raw = json.loads(RULES_PATH.read_text(encoding="utf-8"))
        for key in ("id", "tier", "reason", "paths"):
            with self.subTest(key=key), tempfile.TemporaryDirectory() as tmp:
                broken = {"default": "medium", "rules": [{k: v for k, v in raw["rules"][0].items() if k != key}]}
                path = Path(tmp) / "rules.json"
                path.write_text(json.dumps(broken), encoding="utf-8")
                with self.assertRaises((KeyError, ValueError)):
                    pr_risk.load_rules(path)

    def test_protected_paths_are_review_guard(self):
        for pattern in PROTECTED_PATHS:
            paths = REPRESENTATIVES.get(pattern, () if "*" in pattern else (pattern,))
            self.assertTrue(paths, f"{pattern}의 대표 경로를 REPRESENTATIVES에 적는다")
            for path in paths:
                with self.subTest(pattern=pattern, path=path):
                    self.assertRegex(path, glob_to_regex(pattern))
                    self.assertEqual(tier_of(changed(path)), "review-guard")

    def test_review_md_is_review_guard(self):
        for path in ("REVIEW.md", "notification-core/REVIEW.md", "notification-worker/REVIEW.md", "ai-service/REVIEW.md", "story-service/REVIEW.md"):
            with self.subTest(path=path):
                self.assertEqual(tier_of(changed(path)), "review-guard")

    def test_stage_instructions_are_protected_and_review_guard(self):
        for path in (".agents/pr-review-confirm.md", ".agents/pr-review-security.md"):
            with self.subTest(path=path):
                self.assertEqual(protecting_glob(path), path)
                self.assertEqual(tier_of(changed(path)), "review-guard")

    def test_architecture_test_is_review_guard(self):
        path = "ai-service/src/test/kotlin/me/rgunny/kachi/ai/architecture/ArchitectureTest.kt"
        self.assertIn("arch-test", rules_of(changed(path)))
        self.assertEqual(tier_of(changed(path)), "review-guard")


class ClassifyTests(unittest.TestCase):
    def test_unmatched_file_is_default(self):
        self.assertEqual(tier_of(changed("story-service/src/main/kotlin/story/StoryService.kt")), "medium")

    def test_strictest_rule_wins(self):
        item = changed("docs/decisions/037-코드-리뷰-2단-구성.md")
        self.assertEqual(rules_of(item), {"docs", "rule-source-doc"})
        self.assertEqual(tier_of(item), "medium")
        self.assertEqual(read_of(item), 0)

    def test_docs_only_pr_is_low(self):
        self.assertEqual(tier_of(changed("docs/운영.md"), changed("ai-service/README.md"), changed("README.md")), "low")

    def test_pr_tier_is_the_strictest_file(self):
        self.assertEqual(tier_of(changed("docs/운영.md"), changed("gradlew")), "high")
        self.assertEqual(tier_of(changed("gradlew"), changed("harness.json")), "review-guard")

    def test_build_executables_and_gitignore_are_high(self):
        for path in ("gradle/wrapper/gradle-wrapper.properties", "gradlew", "gradlew.bat", ".gitignore"):
            with self.subTest(path=path):
                self.assertEqual(tier_of(changed(path)), "high")

    def test_dependency_files_are_medium_with_notice(self):
        for path in ("build.gradle.kts", "ai-service/build.gradle.kts", "settings.gradle.kts", "gradle/libs.versions.toml", "gradle.properties"):
            with self.subTest(path=path):
                self.assertEqual(tier_of(changed(path)), "medium")
                self.assertEqual(notices_of(changed(path)), ["새 의존성의 출처를 확인한다"])

    def test_notification_main_code_is_high_and_its_tests_are_medium(self):
        main = "notification-core/src/main/kotlin/me/rgunny/kachi/notification/application/service/DispatchNotificationService.kt"
        test = "notification-core/src/test/kotlin/me/rgunny/kachi/notification/application/service/DispatchNotificationServiceTest.kt"
        self.assertIn("notification", rules_of(changed(main)))
        self.assertEqual(tier_of(changed(main)), "high")
        self.assertEqual(tier_of(changed(test)), "medium")

    def test_auth_core_is_high(self):
        for name in ("config/SecurityConfig.kt", "adapter/outbound/auth/JwtTokenProvider.kt", "adapter/inbound/web/security/JwtAuthenticationFilter.kt"):
            path = "user-service/src/main/kotlin/me/rgunny/kachi/user/" + name
            with self.subTest(path=path):
                self.assertIn("auth-core", rules_of(changed(path)))
                self.assertEqual(tier_of(changed(path)), "high")

    def test_llm_token_usage_is_not_auth_code(self):
        item = changed("ai-service/src/main/kotlin/me/rgunny/kachi/ai/domain/llm/TokenUsage.kt")
        self.assertEqual(rules_of(item), {"llm"})
        self.assertEqual(tier_of(item), "medium")
        self.assertTrue(any(":ai-service:realTest" in notice for notice in notices_of(item)))

    def test_rule_source_docs_are_medium_and_other_docs_are_low(self):
        for path in ("docs/용어사전.md", "docs/도메인모델-notification.md", "docs/decisions/042-리뷰봇-실무-구성.md"):
            with self.subTest(path=path):
                self.assertEqual(tier_of(changed(path)), "medium")
        self.assertEqual(tier_of(changed("docs/전체-사이클-스모크.md")), "low")

    def test_removed_test_file_is_medium_with_notice(self):
        path = "story-service/src/test/kotlin/story/StoryServiceTest.kt"
        removed = changed(path, status="removed")
        self.assertIn("test-removed", rules_of(removed))
        self.assertEqual(tier_of(removed), "medium")
        self.assertEqual(notices_of(removed), ["삭제한 테스트와 사유가 PR 본문에 있는지 확인한다"])

    def test_status_rule_matches_only_that_status(self):
        path = "story-service/src/test/kotlin/story/StoryServiceTest.kt"
        renamed = changed(path, status="renamed", previous="story-service/src/test/kotlin/StoryServiceTest.kt")
        for item in (changed(path), renamed):
            with self.subTest(status=item["status"]):
                self.assertNotIn("test-removed", rules_of(item))
                self.assertEqual(notices_of(item), [])

    def test_renamed_file_matches_rules_of_old_path(self):
        moved = changed("docs/x.py", status="renamed", previous="scripts/harness/x.py")
        self.assertEqual(tier_of(moved), "review-guard")

    def test_renamed_file_keeps_the_default_of_an_unmatched_path(self):
        into_main = changed("story-service/src/main/resources/static/x.svg", status="renamed", previous="docs/images/x.svg")
        out_of_main = changed("docs/Foo.kt", status="renamed", previous="story-service/src/main/kotlin/story/Foo.kt")
        self.assertEqual(tier_of(into_main), "medium")
        self.assertEqual(tier_of(out_of_main), "medium")
        self.assertEqual(tier_of(changed("docs/b.md", status="renamed", previous="docs/a.md")), "low")

    def test_glob_boundaries(self):
        self.assertIn("service-contract", rules_of(changed("ai-contract/src/main/kotlin/A.kt")))
        self.assertNotIn("service-contract", rules_of(changed("x/ai-contract/src/main/A.kt")))

    def test_service_contract_is_medium_with_notice(self):
        item = changed("ai-contract/src/main/kotlin/A.kt")
        self.assertEqual(tier_of(item), "medium")
        self.assertEqual(notices_of(item), ["생산자와 소비자가 같은 PR에서 함께 바뀌었는지 확인한다"])

    def test_missing_files_or_rules_is_high_and_undecided(self):
        for files, config in ((None, CONFIG), ([changed("README.md")], None)):
            result = pr_risk.classify(files, config)
            self.assertEqual(result["tier"], "high")
            self.assertEqual(result["reason"], "판정 불가")

    def test_notice_of_matched_rule_is_collected(self):
        result = pr_risk.classify([changed("ai-service/src/main/kotlin/ai/llm/Client.kt")], CONFIG)
        self.assertEqual(result["tier"], "medium")
        self.assertTrue(any(":ai-service:realTest" in notice for notice in result["notices"]))


class ReadFileTests(unittest.TestCase):
    CORE = "notification-core/src/main/kotlin/A.kt"
    STORY = "story-service/src/main/kotlin/story/A.kt"
    ARCH = "ai-service/src/test/kotlin/me/rgunny/kachi/ai/architecture/ArchitectureTest.kt"

    def test_current_docs_are_read_at_any_tier(self):
        for path in ("docs/모니터링.md", "docs/용어사전.md", "ai-service/README.md", "README.md"):
            with self.subTest(path=path):
                self.assertEqual(read_of(changed(path)), 1)
        for path in ("docs/images/x.svg", "docs/decisions/041-pr-위험-등급과-레이블.md", "experiments/story-goldset/README.md", self.STORY):
            with self.subTest(path=path):
                self.assertEqual(read_of(changed(path)), 0)

    def test_file_matching_two_read_rules_is_counted_once(self):
        self.assertEqual(read_of(changed(".agents/README.md")), 1)

    def test_wording_only_file_is_folded_and_keeps_the_tier(self):
        result = pr_risk.classify([changed(self.CORE), changed(self.STORY)], CONFIG, {self.CORE, self.STORY})
        self.assertEqual((result["tier"], result["read"], result["groups"]), ("high", 0, []))
        self.assertEqual(result["wording"], [self.CORE, self.STORY])
        self.assertEqual(result["notices"], [])
        body = pr_risk.render(result)
        self.assertIn(pr_risk.WORDING_ONLY, body)
        self.assertIn("<details><summary>주석과 테스트 이름만 바뀐 파일 2건</summary>\n\n- `" + self.CORE, body)

    def test_wording_only_file_brings_no_notice(self):
        path = "ai-service/src/main/kotlin/ai/llm/Client.kt"
        self.assertEqual(pr_risk.classify([changed(path)], CONFIG, {path})["notices"], [])

    def test_review_guard_file_is_not_folded(self):
        result = pr_risk.classify([changed(self.ARCH)], CONFIG, {self.ARCH})
        self.assertEqual((result["read"], result["wording"], result["notices"]), (1, [], []))
        self.assertIn(pr_risk.WORDING_ONLY, pr_risk.render(result))

    def test_review_guard_file_with_the_same_code_is_not_another_change(self):
        result = pr_risk.classify([changed(self.CORE), changed(self.ARCH)], CONFIG, {self.CORE, self.ARCH})
        self.assertEqual((result["read"], result["wording"], result["notices"]), (1, [self.CORE], []))

    def test_wording_with_another_change_is_noted(self):
        result = pr_risk.classify([changed(self.CORE), changed(self.STORY)], CONFIG, {self.CORE})
        self.assertEqual(result["notices"], [pr_risk.MIXED_NOTICE])
        self.assertNotIn(pr_risk.WORDING_ONLY, pr_risk.render(result))

    def test_failed_comparison_folds_nothing_and_says_so(self):
        result = pr_risk.classify([changed(self.CORE)], CONFIG, None)
        self.assertEqual((result["read"], result["wording"]), (1, []))
        self.assertIn("가려내지 못했다", pr_risk.render(result))
        self.assertNotIn("가려내지 못했다", pr_risk.render(pr_risk.classify([changed(self.CORE)], CONFIG)))


class RenderTests(unittest.TestCase):
    def test_first_two_lines(self):
        files = [changed("gradlew"), changed("docs/images/x.svg"), changed("harness.json")]
        lines = pr_risk.render(pr_risk.classify(files, CONFIG)).splitlines()
        self.assertEqual(lines[0], pr_risk.MARKER)
        self.assertEqual(lines[1], "등급: review-guard · 사람이 읽을 파일 2 / 전체 3")

    def test_undecided_is_stated(self):
        lines = pr_risk.render(pr_risk.classify(None, CONFIG)).splitlines()
        self.assertEqual(lines[1], "등급: high · 판정 불가")

    def test_file_lines_are_capped(self):
        files = [changed(f"scripts/harness/f{i}.py") for i in range(pr_risk.FILE_LIMIT + 10)]
        body = pr_risk.render(pr_risk.classify(files, CONFIG))
        self.assertEqual(sum(1 for line in body.splitlines() if "scripts/harness/f" in line), pr_risk.FILE_LIMIT)
        self.assertIn("그 밖 10건", body)

    def test_cap_applies_to_each_group(self):
        files = [changed(f"scripts/harness/f{i}.py") for i in range(pr_risk.FILE_LIMIT + 1)]
        files += [changed(f"docs/문서{i}.md") for i in range(5)]
        body = pr_risk.render(pr_risk.classify(files, CONFIG))
        self.assertIn(f"**review-guard** (review-guard, {pr_risk.FILE_LIMIT + 1}건)", body)
        self.assertIn("그 밖 1건", body)
        self.assertEqual(sum(1 for line in body.splitlines() if "docs/문서" in line), 5)

    def test_backtick_in_file_name_stays_inside_the_code_span(self):
        body = pr_risk.render(pr_risk.classify([changed("scripts/harness/a` @someone `b.py")], CONFIG))
        line = next(line for line in body.splitlines() if "someone" in line)
        self.assertEqual(line.count("`"), 2)

    def test_file_name_is_cleaned_to_one_line(self):
        files = [changed("scripts/harness/<!-- pr-risk -->\n등급: low.py")]
        self.assertEqual(tier_of(*files), "review-guard")
        body = pr_risk.render(pr_risk.classify(files, CONFIG))
        self.assertEqual(body.count(pr_risk.MARKER), 1)
        self.assertIn("&lt;!-- pr-risk --&gt; 등급: low.py", body)
        self.assertEqual(sum(1 for line in body.splitlines() if line.startswith("등급:")), 1)


class FetchTests(unittest.TestCase):
    def fetch(self, count, names):
        listing = "\n".join(json.dumps({"filename": name, "status": "modified"}) for name in names)
        with mock.patch.object(github_api, "gh", side_effect=[str(count), listing]):
            return pr_risk.fetch_files("o/r", 1)

    def test_returns_the_listing_when_the_count_matches(self):
        self.assertEqual([item["filename"] for item in self.fetch(2, ["a", "b"])], ["a", "b"])

    def test_line_separator_in_a_file_name_does_not_split_the_listing(self):
        name = "scripts/harness/a\u2028b\u0085c.py"
        listing = json.dumps({"filename": name, "status": "added"}, ensure_ascii=False)
        with mock.patch.object(github_api, "gh", side_effect=["1", listing + "\n"]):
            files = pr_risk.fetch_files("o/r", 1)
        self.assertEqual([item["filename"] for item in files], [name])
        self.assertEqual(pr_risk.classify(files, CONFIG)["tier"], "review-guard")

    def test_truncated_listing_is_undecided(self):
        self.assertIsNone(self.fetch(3001, ["a", "b"]))

    def test_api_failure_is_undecided(self):
        with mock.patch.object(github_api, "gh", side_effect=RuntimeError("boom")):
            self.assertIsNone(pr_risk.fetch_files("o/r", 1))


class WordingOnlyFilesTests(unittest.TestCase):
    MAIN = "app/src/main/kotlin/A.kt"
    CODE = "app/src/main/kotlin/B.kt"

    def change(self, repo, main, code):
        repo.write(self.MAIN, main)
        repo.write(self.CODE, code)
        repo.commit("change")

    def listing(self, repo):
        """지금 head의 파일 목록. GitHub의 파일 목록처럼 head의 blob을 함께 준다."""
        return [{**changed(path), "sha": git("rev-parse", f"HEAD:{path}", cwd=repo.root).strip()} for path in (self.MAIN, self.CODE)]

    def judge(self, repo, files, head_sha, root=None):
        with mock.patch.object(github_api, "gh", return_value=json.dumps(["main", head_sha])):
            return pr_risk.wording_only_files(root or repo.root, "o/r", 1, files)

    def test_returns_only_files_whose_code_is_the_same(self):
        with Repo() as repo:
            self.change(repo, "// a\nclass A\n", "class B\n")
            git("update-ref", "refs/remotes/origin/main", "HEAD", cwd=repo.root)
            self.change(repo, "// b\nclass A\n", "class C\n")
            self.assertEqual(self.judge(repo, self.listing(repo), head(repo)), {self.MAIN})
            self.assertEqual(self.judge(repo, self.listing(repo), head(repo), root=repo.root / "app/src"), {self.MAIN})

    def test_file_changed_after_the_compared_head_is_left_out(self):
        with Repo() as repo:
            self.change(repo, "// a\nclass A\n", "class B\n")
            git("update-ref", "refs/remotes/origin/main", "HEAD", cwd=repo.root)
            self.change(repo, "// b\nclass A\n", "// b\nclass B\n")
            compared = head(repo)
            self.change(repo, "// b\nclass C\n", "// b\nclass B\n")
            self.assertEqual(self.judge(repo, self.listing(repo), compared), {self.CODE})

    def test_missing_commit_or_failed_api_is_none(self):
        with Repo() as repo, contextlib.redirect_stderr(io.StringIO()):
            self.assertIsNone(self.judge(repo, [changed(self.MAIN)], "0" * 40))
            with mock.patch.object(github_api, "gh", side_effect=RuntimeError("boom")):
                self.assertIsNone(pr_risk.wording_only_files(repo.root, "o/r", 1, [changed(self.MAIN)]))


class MainTests(unittest.TestCase):
    def test_workflow_arguments_are_accepted(self):
        workflow = (SCRIPTS_DIR.parents[1] / ".github/workflows/pr-risk.yml").read_text(encoding="utf-8")
        arguments = shlex.split(re.search(r"pr_risk\.py (.*)", workflow).group(1).replace("$PR", "1"))
        with mock.patch.object(pr_risk, "fetch_files", return_value=[]), mock.patch.object(pr_risk, "apply") as apply, \
                contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(pr_risk.main(arguments), 0)
        apply.assert_called_once()

    def test_unreadable_comment_listing_ends_with_exit_1(self):
        with mock.patch.object(pr_risk, "fetch_files", return_value=[]), \
                mock.patch.object(pr_risk, "apply", side_effect=ValueError("bad json")):
            self.assertEqual(pr_risk.main(["--repo", "o/r", "--pr", "1", "--apply"]), 1)


class LabelTests(unittest.TestCase):
    def test_replaces_other_risk_label_and_keeps_the_rest(self):
        self.assertEqual(pr_risk.label_changes({"risk:low", "bug"}, "high"), (["risk:high"], ["risk:low"]))

    def test_no_change_when_label_is_right(self):
        self.assertEqual(pr_risk.label_changes({"risk:medium", "bug"}, "medium"), ([], []))

    def test_two_risk_labels_become_one(self):
        self.assertEqual(pr_risk.label_changes({"risk:low", "risk:high"}, "high"), ([], ["risk:low"]))

    def test_unknown_risk_like_label_is_left_alone(self):
        self.assertEqual(pr_risk.label_changes({"risk:accepted"}, "low"), (["risk:low"], []))


class OwnCommentTests(unittest.TestCase):
    def test_ignores_marker_from_other_account(self):
        comments = [
            {"id": 1, "user": {"login": github_api.BOT_LOGIN}, "body": pr_risk.MARKER + "\n등급: low"},
            {"id": 2, "user": {"login": "someone"}, "body": pr_risk.MARKER + "\n등급: low"},
            {"id": 3, "user": {"login": github_api.BOT_LOGIN}, "body": MARKER + "\n판정"},
        ]
        self.assertEqual(pr_risk.find_own_comment(comments)["id"], 1)
        self.assertIsNone(pr_risk.find_own_comment(comments[1:]))


if __name__ == "__main__":
    unittest.main()
