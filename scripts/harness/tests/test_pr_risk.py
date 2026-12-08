from __future__ import annotations

import json
import unittest

import pr_risk

RULES = json.loads(pr_risk.DEFAULT_RULES.read_text(encoding="utf-8"))


def entry(path, patch="@@ -1 +1 @@\n-a\n+b\n", status="modified", previous=None):
    return {"filename": path, "previous_filename": previous, "status": status, "patch": patch}


def tier_of(*files, body="", content=None):
    return pr_risk.assess(list(files), RULES, body, content)["tier"]


class TierTest(unittest.TestCase):
    def test_strictest_rule_wins(self):
        code = entry("story-service/src/main/kotlin/A.kt")
        contract = entry("story-contract/src/main/kotlin/Event.kt")
        guard = entry(".github/workflows/ci.yml")
        self.assertEqual(tier_of(code), "medium")
        self.assertEqual(tier_of(code, contract), "high")
        self.assertEqual(tier_of(code, contract, guard), "review-guard")

    def test_low_only_when_every_file_is_allowed(self):
        self.assertEqual(tier_of(entry("docs/도메인모델-ai.md"), entry("ai-service/README.md")), "low")
        self.assertEqual(tier_of(entry("docs/도메인모델-ai.md"), entry("ai-service/src/main/kotlin/A.kt")), "medium")

    def test_rule_source_doc_is_not_low(self):
        result = pr_risk.assess([entry("docs/개발가이드.md")], RULES)
        self.assertEqual(result["tier"], "medium")
        self.assertIn("docs/개발가이드.md", result["read_files"])

    def test_renamed_file_matches_old_path(self):
        moved = entry("docs/old-guide.md", status="renamed", previous=".agents/pr-review-common.md")
        self.assertEqual(tier_of(moved), "review-guard")

    def test_missing_patch_is_high(self):
        result = pr_risk.assess([entry("story-service/src/main/kotlin/A.kt", patch=None)], RULES)
        self.assertEqual(result["tier"], "high")
        self.assertIn("patch-missing", result["rules"])

    def test_removed_file_without_patch_is_not_patch_missing(self):
        result = pr_risk.assess([entry("story-service/src/main/kotlin/A.kt", patch=None, status="removed")], RULES)
        self.assertNotIn("patch-missing", result["rules"])

    def test_oversized_by_file_count(self):
        many = [entry(f"docs/n{i}.md") for i in range(RULES["oversized"]["files"] + 1)]
        result = pr_risk.assess(many, RULES)
        self.assertTrue(result["oversized"])
        self.assertEqual(result["tier"], "high")
        self.assertIn("oversized-change", result["rules"])

    def test_oversized_by_line_count(self):
        big = dict(entry("docs/big.md"), additions=RULES["oversized"]["lines"] + 1, deletions=0)
        self.assertTrue(pr_risk.assess([big], RULES)["oversized"])

    def test_failure_is_high_and_undecidable(self):
        result = pr_risk.assess([entry("a.kt")], {"rules": [{"id": "x", "tier": "high", "paths": ["**"], "lines": ["("]}]})
        self.assertEqual(result["tier"], "high")
        self.assertTrue(result["reason"].startswith(pr_risk.UNDECIDABLE))

    def test_no_files_is_high(self):
        self.assertEqual(pr_risk.assess([], RULES)["tier"], "high")

    def test_line_rule_needs_matching_line(self):
        harmless = entry("infra/docker-compose.kafka.yml", "@@ -1 +1 @@\n-# a\n+# b\n")
        exposed = entry("infra/docker-compose.kafka.yml", "@@ -1 +1 @@\n-    image: a\n+    ports:\n")
        self.assertEqual(tier_of(harmless), "medium")
        self.assertEqual(tier_of(exposed), "high")

    def test_added_disabled_annotation_weakens_checks(self):
        disabled = entry("story-service/src/test/kotlin/ATest.kt", "@@ -1 +1,2 @@\n class A\n+@Disabled\n")
        self.assertIn("check-weakened", pr_risk.assess([disabled], RULES)["rules"])

    def test_removed_test_file_weakens_checks(self):
        gone = entry("story-service/src/test/kotlin/ATest.kt", "@@ -1 +0,0 @@\n-class A\n", status="removed")
        self.assertIn("check-weakened", pr_risk.assess([gone], RULES)["rules"])

    def test_test_moved_out_of_ci_run_paths_weakens_checks(self):
        moved = entry("story-service/src/realTest/kotlin/ATest.kt", patch=None, status="renamed",
                      previous="story-service/src/test/kotlin/ATest.kt")
        moved["changes"] = 0
        result = pr_risk.assess([moved], RULES)
        self.assertIn("check-weakened", result["rules"])
        self.assertEqual(result["tier"], "high")

    def test_test_renamed_inside_test_paths_is_not_weakened(self):
        moved = entry("story-service/src/test/kotlin/BTest.kt", status="renamed",
                      previous="story-service/src/test/kotlin/ATest.kt")
        self.assertNotIn("check-weakened", pr_risk.assess([moved], RULES)["rules"])

    def test_architecture_test_change_weakens_checks(self):
        arch = entry("story-service/src/test/kotlin/me/rgunny/kachi/story/architecture/ArchitectureTest.kt")
        self.assertIn("check-weakened", pr_risk.assess([arch], RULES)["rules"])

    def test_build_tool_run_by_ci_is_high(self):
        for path in ("gradlew", "gradle/wrapper/gradle-wrapper.properties"):
            with self.subTest(path=path):
                result = pr_risk.assess([entry(path)], RULES)
                self.assertEqual(result["tier"], "high")
                self.assertIn("build-tool", result["rules"])

    def test_review_adr_is_rule_source_doc(self):
        result = pr_risk.assess([entry("docs/decisions/041-pr-위험-등급과-레이블.md")], RULES)
        self.assertEqual(result["tier"], "medium")
        self.assertIn("rule-source-doc", result["rules"])


class NoContentChangeTest(unittest.TestCase):
    def test_rename_without_patch_stays_patch_missing(self):
        # 바이너리의 이름·내용 변경도 changes 0, patch 없음으로 와서 순수 이름 변경과 구분되지 않는다
        moved = entry("infra/certs/b.p12", patch=None, status="renamed", previous="infra/certs/a.p12")
        moved["changes"] = 0
        self.assertIn("patch-missing", pr_risk.assess([moved], RULES)["rules"])

    def test_test_renamed_out_of_source_form_without_patch_is_high(self):
        moved = entry("story-service/src/test/kotlin/ATest.kt.off", patch=None, status="renamed",
                      previous="story-service/src/test/kotlin/ATest.kt")
        moved["changes"] = 0
        self.assertEqual(pr_risk.assess([moved], RULES)["tier"], "high")

    def test_empty_file_added_is_not_patch_missing(self):
        empty = dict(entry("story-service/src/test/kotlin/ATest.kt", patch=None, status="added"),
                     changes=0, sha=pr_risk.EMPTY_BLOB)
        self.assertNotIn("patch-missing", pr_risk.assess([empty], RULES)["rules"])

    def test_non_empty_added_file_without_patch_is_patch_missing(self):
        binary = dict(entry("docs/a.png", patch=None, status="added"), changes=0, sha="1" * 40)
        self.assertIn("patch-missing", pr_risk.assess([binary], RULES)["rules"])

    def test_changed_file_without_patch_is_patch_missing(self):
        big = dict(entry("story-service/src/main/kotlin/B.kt", patch=None), changes=5000)
        self.assertIn("patch-missing", pr_risk.assess([big], RULES)["rules"])


class GlobTest(unittest.TestCase):
    def test_double_star_matches_zero_or_more_dirs(self):
        self.assertTrue(pr_risk.glob_match("build.gradle.kts", "**/build.gradle.kts"))
        self.assertTrue(pr_risk.glob_match("a/b/build.gradle.kts", "**/build.gradle.kts"))
        self.assertFalse(pr_risk.glob_match("a/b.kt", "*.kt"))
        self.assertTrue(pr_risk.glob_match(".github/workflows/ci.yml", ".github/**"))


YAML = """\
spring:
  kafka:
    bootstrap-servers: localhost:9092
kachi:
  ai:
    llm:
      models:
        OLLAMA: { timeout: 150s }
      uses:
        STORY_SUMMARY:
          # 주석
          candidates: [OLLAMA]
    outbox:
      relay:
        - name: first
          value: 1
"""


class YamlAncestorTest(unittest.TestCase):
    def setUp(self):
        self.lines = YAML.splitlines()

    def test_nested_key_path(self):
        self.assertEqual(pr_risk.yaml_ancestor(self.lines, 7), "kachi.ai.llm.models.OLLAMA")
        self.assertEqual(pr_risk.yaml_ancestor(self.lines, 11), "kachi.ai.llm.uses.STORY_SUMMARY.candidates")

    def test_comment_line_belongs_to_enclosing_key(self):
        self.assertEqual(pr_risk.yaml_ancestor(self.lines, 10), "kachi.ai.llm.uses.STORY_SUMMARY")

    def test_sequence_item_skips_item_key(self):
        self.assertEqual(pr_risk.yaml_ancestor(self.lines, 15), "kachi.ai.outbox.relay.value")

    def test_unresolvable_forms_return_none(self):
        for extra in ("base: &base\n  a: 1\n", "---\n", "\ta: 1\n", "text: |\n  line\n", "m: {a: 1,\n  b: 2}\n", "seq: [a,\n  b]\n"):
            with self.subTest(extra=extra):
                self.assertIsNone(pr_risk.yaml_ancestor((YAML + extra).splitlines(), 2))


def yaml_entry(old_line, new_line, number):
    patch = f"@@ -{number + 1} +{number + 1} @@\n-{old_line}\n+{new_line}\n"
    return entry("ai-service/src/main/resources/application.yaml", patch)


class YamlRuleTest(unittest.TestCase):
    def content(self, text):
        return lambda side, path: text

    def test_change_outside_prefix_does_not_hit(self):
        changed = yaml_entry("    bootstrap-servers: localhost:9092", "    bootstrap-servers: kafka:9092", 2)
        result = pr_risk.assess([changed], RULES, content=self.content(YAML))
        self.assertNotIn("llm-config", result["rules"])

    def test_change_under_prefix_hits(self):
        changed = yaml_entry("          candidates: [OLLAMA]", "          candidates: [OTHER]", 11)
        result = pr_risk.assess([changed], RULES, content=self.content(YAML))
        self.assertIn("llm-config", result["rules"])
        self.assertEqual(result["checks"][0]["task"], ":ai-service:realTest")

    def test_unresolvable_file_hits_by_file(self):
        changed = yaml_entry("    bootstrap-servers: localhost:9092", "    bootstrap-servers: kafka:9092", 2)
        result = pr_risk.assess([changed], RULES, content=self.content(YAML + "---\n"))
        self.assertIn("llm-config", result["rules"])

    def test_ancestor_key_change_hits(self):
        changed = yaml_entry("  ai:", "  ai2:", 4)
        self.assertIn("llm-config", pr_risk.assess([changed], RULES, content=self.content(YAML))["rules"])

    def test_sibling_of_prefix_does_not_hit(self):
        changed = yaml_entry("    outbox:", "    outbox2:", 12)
        self.assertNotIn("llm-config", pr_risk.assess([changed], RULES, content=self.content(YAML))["rules"])

    def test_yml_extension_is_llm_config(self):
        changed = dict(yaml_entry("          candidates: [OLLAMA]", "          candidates: [OTHER]", 11),
                       filename="ai-service/src/main/resources/application-local.yml")
        self.assertIn("llm-config", pr_risk.assess([changed], RULES, content=self.content(YAML))["rules"])

    def test_without_content_hits_by_file(self):
        changed = yaml_entry("    bootstrap-servers: localhost:9092", "    bootstrap-servers: kafka:9092", 2)
        self.assertIn("llm-config", pr_risk.assess([changed], RULES)["rules"])


LLM_CODE = entry("ai-service/src/main/kotlin/me/rgunny/kachi/ai/domain/llm/LlmModel.kt")


def status_for(body):
    checks = pr_risk.assess([LLM_CODE], RULES, body)["checks"]
    return checks[0]["status"], checks[0]["profile"]


class CheckReportTest(unittest.TestCase):
    def test_not_run_line_is_not_counted_as_run(self):
        body = "## 테스트\n- 미실행: ./gradlew :ai-service:realTest (과금 계정 필요)\n"
        self.assertEqual(status_for(body)[0], pr_risk.NOT_RUN)

    def test_passed_run_is_reported(self):
        body = "## 테스트\n- 실행: ./gradlew :ai-service:realTest -> 통과\n"
        self.assertEqual(status_for(body), (pr_risk.RAN, "default"))

    def test_failed_result_is_failed(self):
        body = "## 테스트\n- 실행: ./gradlew :ai-service:realTest -> 실패\n"
        self.assertEqual(status_for(body)[0], pr_risk.FAILED)

    def test_line_outside_test_section_is_ignored(self):
        body = "## 변경\n- 실행: ./gradlew :ai-service:realTest -> 통과\n## 테스트\n- 없음\n"
        self.assertEqual(status_for(body)[0], pr_risk.MISSING)

    def test_local_profile_is_accepted(self):
        body = "## 테스트\n- 실행: ./gradlew :ai-service:realTest -Pkachi.llm.profile=local -> 통과\n"
        self.assertEqual(status_for(body), (pr_risk.RAN, "local"))

    def test_unlisted_profile_is_rejected(self):
        body = "## 테스트\n- 실행: ./gradlew :ai-service:realTest -Pkachi.llm.profile=prod -> 통과\n"
        self.assertEqual(status_for(body), (pr_risk.PROFILE_REJECTED, "prod"))

    def test_other_task_does_not_count(self):
        body = "## 테스트\n- 실행: ./gradlew :ai-service:test -> 통과\n"
        self.assertEqual(status_for(body)[0], pr_risk.MISSING)


class ParseDiffTest(unittest.TestCase):
    def test_statuses_and_rename(self):
        diff = (
            "diff --git a/x.md b/y.md\nsimilarity index 90%\nrename from x.md\nrename to y.md\n@@ -1 +1 @@\n-a\n+b\n"
            "diff --git a/n.kt b/n.kt\nnew file mode 100644\n--- /dev/null\n+++ b/n.kt\n@@ -0,0 +1 @@\n+x\n"
            "diff --git a/d.kt b/d.kt\ndeleted file mode 100644\n--- a/d.kt\n+++ /dev/null\n@@ -1 +0,0 @@\n-x\n"
        )
        files = pr_risk.parse_unified_diff(diff)
        self.assertEqual([(f["filename"], f["status"], f["previous_filename"]) for f in files],
                         [("y.md", "renamed", "x.md"), ("n.kt", "added", None), ("d.kt", "removed", None)])


if __name__ == "__main__":
    unittest.main()
