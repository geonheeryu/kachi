package me.rgunny.kachi.ai.adapter.monitoring

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.ai.domain.llm.LlmFailureCode
import me.rgunny.kachi.ai.domain.llm.LlmModel
import me.rgunny.kachi.ai.domain.llm.LlmUse
import me.rgunny.kachi.ai.domain.llm.TokenUsage
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("LlmMetrics")
class LlmMetricsTest {

    private val registry = SimpleMeterRegistry()
    private val metrics = LlmMetrics(registry)

    @Test
    @DisplayName("호출을 성공, 실패, 차단으로 가르고 실패 코드를 counter의 tag로만 단다")
    fun recordCallResults() {
        metrics.recordCallSucceeded(MODEL, LlmUse.STORY_SUMMARY, ELAPSED)
        metrics.recordCallFailed(MODEL, LlmUse.STORY_SUMMARY, LlmFailureCode.LLM_TIMEOUT, ELAPSED)
        metrics.recordCallFailed(MODEL, LlmUse.KEYWORD_EXPANSION, LlmFailureCode.LLM_NOT_PERMITTED, ELAPSED)

        assertEquals(1.0, calls("STORY_SUMMARY", "success", "NONE"))
        assertEquals(1.0, calls("STORY_SUMMARY", "failed", "LLM_TIMEOUT"))
        assertEquals(1.0, calls("KEYWORD_EXPANSION", "not_permitted", "LLM_NOT_PERMITTED"))
        assertEquals(1, durations("STORY_SUMMARY", "success"))
        assertEquals(1, durations("STORY_SUMMARY", "failed"))
        assertEquals(1, durations("KEYWORD_EXPANSION", "not_permitted"))
    }

    @Test
    @DisplayName("token은 입력과 출력을 나눠 더하고, 보고되지 않은 사용량은 따로 센다")
    fun recordUsage() {
        metrics.recordUsage(MODEL, LlmUse.STORY_SUMMARY, TokenUsage(inputTokens = 100, outputTokens = 20), reported = true)
        metrics.recordUsage(MODEL, LlmUse.STORY_SUMMARY, TokenUsage(inputTokens = 0, outputTokens = 5), reported = false)

        assertEquals(100.0, tokens("input"))
        assertEquals(25.0, tokens("output"))
        assertEquals(1.0, usageUnknown())
    }

    @Test
    @DisplayName("token은 용도마다 따로 더한다")
    fun recordUsagePerUse() {
        metrics.recordUsage(MODEL, LlmUse.STORY_SUMMARY, TokenUsage(inputTokens = 100, outputTokens = 20), reported = true)
        metrics.recordUsage(MODEL, LlmUse.KEYWORD_EXPANSION, TokenUsage(inputTokens = 9, outputTokens = 3), reported = true)

        assertEquals(100.0, tokens("input"))
        assertEquals(20.0, tokens("output"))
    }

    @Test
    @DisplayName("후보를 등록하면 성공과 모든 실패 코드의 counter가 0으로 있다")
    fun registerCallsAtZero() {
        metrics.registerCalls(MODEL, LlmUse.STORY_SUMMARY)

        val counters = registry.find(AiMetricContract.LLM_CALL).counters()
        assertEquals(1 + LlmFailureCode.entries.size, counters.size)
        assertTrue(counters.all { it.count() == 0.0 })
        assertEquals(0.0, calls("STORY_SUMMARY", "not_permitted", "LLM_NOT_PERMITTED"))
        assertEquals(0.0, calls("STORY_SUMMARY", "failed", "LLM_RATE_LIMITED"))
    }

    @Test
    @DisplayName("후보를 등록하면 token, 사용량 모름, 입력 잘림의 counter가 0으로 있다")
    fun registerUsageAtZero() {
        metrics.registerUsage(MODEL, LlmUse.STORY_SUMMARY)

        assertEquals(0.0, tokens("input"))
        assertEquals(0.0, tokens("output"))
        assertEquals(0.0, usageUnknown())
        assertEquals(0.0, registry.get(AiMetricContract.LLM_INPUT_TRUNCATED).tags("model", MODEL.name).counter().count())
    }

    @Test
    @DisplayName("차단 gauge는 이유 넷마다 하나이고 걸린 이유만 1이다")
    fun exposeBlockReasons() {
        var reasons = emptySet<LlmBlockReason>()
        metrics.registerModelBlocked(MODEL) { reasons }

        assertEquals(
            mapOf("circuit_open" to 0.0, "cooldown" to 0.0, "model_hold" to 0.0, "provider_hold" to 0.0),
            blocked()
        )

        reasons = setOf(LlmBlockReason.CIRCUIT_OPEN, LlmBlockReason.PROVIDER_HOLD)
        assertEquals(
            mapOf("circuit_open" to 1.0, "cooldown" to 0.0, "model_hold" to 0.0, "provider_hold" to 1.0),
            blocked()
        )

        reasons = setOf(LlmBlockReason.COOLDOWN, LlmBlockReason.MODEL_HOLD)
        assertEquals(
            mapOf("circuit_open" to 0.0, "cooldown" to 1.0, "model_hold" to 1.0, "provider_hold" to 0.0),
            blocked()
        )
    }

    @Test
    @DisplayName("호출할 수 있는 후보 수를 용도마다 읽을 때의 값으로 낸다")
    fun exposeAvailableCandidates() {
        var available = 2
        metrics.registerCandidatesAvailable(LlmUse.STORY_SUMMARY) { available }
        metrics.registerCandidatesAvailable(LlmUse.KEYWORD_EXPANSION) { 1 }

        assertEquals(2.0, candidatesAvailable("STORY_SUMMARY"))
        available = 0
        assertEquals(0.0, candidatesAvailable("STORY_SUMMARY"))
        assertEquals(1.0, candidatesAvailable("KEYWORD_EXPANSION"))
    }

    @Test
    @DisplayName("지표마다 계약의 tag key만 단다")
    fun exposeOnlyContractTagKeys() {
        recordAll(metrics)

        assertTagKeys(AiMetricContract.LLM_CALL, setOf("model", "use", "result", "failure_code"))
        assertTagKeys(AiMetricContract.LLM_CALL_DURATION, setOf("model", "use", "result"))
        assertTagKeys(AiMetricContract.LLM_TOKENS, setOf("model", "use", "type"))
        assertTagKeys(AiMetricContract.LLM_USAGE_UNKNOWN, setOf("model"))
        assertTagKeys(AiMetricContract.LLM_MODEL_BLOCKED, setOf("model", "reason"))
        assertTagKeys(AiMetricContract.LLM_CANDIDATES_AVAILABLE, setOf("use"))
    }

    @Test
    @DisplayName("Prometheus 이름으로 노출한다")
    fun exposePrometheusNames() {
        val prometheusRegistry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)
        recordAll(LlmMetrics(prometheusRegistry))

        val scrape = prometheusRegistry.scrape()
        listOf(
            "kachi_ai_llm_call_total{",
            "kachi_ai_llm_call_duration_seconds_count{",
            "kachi_ai_llm_tokens_total{",
            "kachi_ai_llm_usage_unknown_total{",
            "kachi_ai_llm_model_blocked{",
            "kachi_ai_llm_candidates_available{"
        ).forEach { name -> assertTrue(scrape.contains("\n$name"), "missing Prometheus metric: $name") }
    }

    private fun recordAll(target: LlmMetrics) {
        target.recordCallSucceeded(MODEL, LlmUse.STORY_SUMMARY, ELAPSED)
        target.recordUsage(MODEL, LlmUse.STORY_SUMMARY, TokenUsage(inputTokens = 1, outputTokens = 1), reported = false)
        target.registerModelBlocked(MODEL) { emptySet() }
        target.registerCandidatesAvailable(LlmUse.STORY_SUMMARY) { 1 }
    }

    private fun calls(use: String, result: String, failureCode: String): Double {
        return registry.get(AiMetricContract.LLM_CALL)
            .tags("model", MODEL.name, "use", use, "result", result, "failure_code", failureCode)
            .counter()
            .count()
    }

    private fun durations(use: String, result: String): Long {
        return registry.get(AiMetricContract.LLM_CALL_DURATION)
            .tags("model", MODEL.name, "use", use, "result", result)
            .timer()
            .count()
    }

    private fun tokens(type: String): Double {
        return registry.get(AiMetricContract.LLM_TOKENS).tags("model", MODEL.name, "use", "STORY_SUMMARY", "type", type).counter().count()
    }

    private fun usageUnknown(): Double {
        return registry.get(AiMetricContract.LLM_USAGE_UNKNOWN).tags("model", MODEL.name).counter().count()
    }

    private fun blocked(): Map<String, Double> {
        return registry.get(AiMetricContract.LLM_MODEL_BLOCKED).tags("model", MODEL.name).gauges()
            .associate { it.id.getTag("reason").orEmpty() to it.value() }
    }

    private fun candidatesAvailable(use: String): Double {
        return registry.get(AiMetricContract.LLM_CANDIDATES_AVAILABLE).tags("use", use).gauge().value()
    }

    private fun assertTagKeys(name: String, expected: Set<String>) {
        registry.get(name).meters().forEach { meter ->
            assertEquals(expected, meter.id.tags.map { it.key }.toSet(), meter.id.toString())
        }
    }

    private companion object {
        val MODEL = LlmModel.GROQ_QWEN3_27B
        val ELAPSED: Duration = Duration.ofMillis(5)
    }
}
