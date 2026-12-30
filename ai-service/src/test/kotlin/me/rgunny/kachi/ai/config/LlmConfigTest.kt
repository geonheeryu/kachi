package me.rgunny.kachi.ai.config

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.adapter.monitoring.AiMetricContract
import me.rgunny.kachi.ai.adapter.monitoring.LlmMetrics
import me.rgunny.kachi.ai.adapter.outbound.llm.GuardedLlmModel
import me.rgunny.kachi.ai.application.exception.LlmProviderException
import me.rgunny.kachi.ai.domain.llm.LlmBilling
import me.rgunny.kachi.ai.domain.llm.LlmFailureCode
import me.rgunny.kachi.ai.domain.llm.LlmModel
import me.rgunny.kachi.ai.domain.llm.LlmProvider
import me.rgunny.kachi.ai.domain.llm.LlmUse
import me.rgunny.kachi.ai.fixture.AiTestFixture
import me.rgunny.kachi.ai.support.MutableClock
import me.rgunny.kachi.ai.support.TestLlmServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper

/**
 * 조립한 호출 포트로 보낸 호출이 지표로 기록되는지 보는 배선 테스트.
 *
 * LLM은 테스트 JVM 안의 stub이 받는다.
 */
@DisplayName("LlmConfig의 지표 배선")
class LlmConfigTest {

    private val llm = TestLlmServer()
    private val clock = MutableClock()
    private val registry = SimpleMeterRegistry()
    private val metrics = LlmMetrics(registry)
    private val properties = AiTestFixture.llmProperties(
        providers = mapOf(
            LlmProvider.OLLAMA to AiTestFixture.providerProperties(
                billing = LlmBilling.SELF_HOSTED,
                apiKey = "",
                baseUrl = llm.baseUrl
            )
        ),
        uses = LlmUse.entries.associateWith { LlmProperties.UseProperties(listOf(MODEL)) }
    )
    private val config = LlmConfig()
    private val guards = config.guardedLlmModels(
        properties = properties,
        circuitBreakerRegistry = LlmCircuitBreakerConfig().llmCircuitBreakerRegistry(properties),
        providerHoldRegistry = config.providerHoldRegistry(),
        jsonMapper = JsonMapper.builder().build(),
        metrics = metrics,
        clock = clock
    )
    private val port = config.llmProviderPort(properties, guards, metrics, clock)

    @AfterEach
    fun closeServer() {
        llm.close()
    }

    @Test
    @DisplayName("조립만 해도 후보의 호출과 token counter가 0으로 있다")
    fun registerSeriesBeforeFirstCall() {
        LlmUse.entries.forEach { use ->
            assertEquals(0.0, calls(use, "success", "NONE"))
            assertEquals(0.0, calls(use, "not_permitted", "LLM_NOT_PERMITTED"))
            assertEquals(1.0, candidatesAvailable(use))
            assertEquals(0.0, tokens(use, "input"))
        }
        assertTrue(registry.get(AiMetricContract.LLM_MODEL_BLOCKED).gauges().all { it.value() == 0.0 })
    }

    @Test
    @DisplayName("호출 포트로 보낸 요약의 결과와 token을 기록한다")
    fun recordCallThroughPort() = runBlocking {
        llm.enqueueStorySummary()

        port.summarizeStory(listOf(AiTestFixture.keyword()), null, listOf(AiTestFixture.storySummaryArticle()))

        assertEquals(1.0, calls(LlmUse.STORY_SUMMARY, "success", "NONE"))
        assertEquals(10.0, tokens(LlmUse.STORY_SUMMARY, "input"))
        assertEquals(20.0, tokens(LlmUse.STORY_SUMMARY, "output"))
        assertEquals(0.0, tokens(LlmUse.KEYWORD_EXPANSION, "input"))
    }

    @Test
    @DisplayName("요약 후보의 입력 예산이 가장 긴 직전 요약과 기사 한 건보다 작으면 조립에 실패한다")
    fun failWhenBudgetCannotHoldOneArticle() {
        val error = assertFailsWith<IllegalArgumentException> { guardsOf(summaryModelBudget = 2_000) }

        assertTrue(error.message.orEmpty().contains(MODEL.name))
    }

    @Test
    @DisplayName("요약 후보가 아닌 모델의 작은 입력 예산은 조립을 막지 않는다")
    fun ignoreBudgetOfNonSummaryCandidate() {
        assertEquals(2, guardsOf(expansionModelBudget = 2_000).size)
    }

    @Test
    @DisplayName("rate limit 뒤의 호출은 not_permitted로 기록하고 쉬는 동안 cooldown과 후보 0을 낸다")
    fun recordBlockedCallThroughGuard() = runBlocking {
        llm.enqueueRateLimited(retryAfterSeconds = 30)

        repeat(2) { assertFailsWith<LlmProviderException> { port.expandKeyword(AiTestFixture.keyword(), 3) } }

        assertEquals(1, llm.requests.size)
        assertEquals(1.0, calls(LlmUse.KEYWORD_EXPANSION, "failed", LlmFailureCode.LLM_RATE_LIMITED.name))
        assertEquals(1.0, calls(LlmUse.KEYWORD_EXPANSION, "not_permitted", LlmFailureCode.LLM_NOT_PERMITTED.name))
        assertEquals(1.0, blocked("cooldown"))
        assertEquals(0.0, candidatesAvailable(LlmUse.KEYWORD_EXPANSION))

        clock.advance(Duration.ofSeconds(30))

        assertEquals(0.0, blocked("cooldown"))
        assertEquals(1.0, candidatesAvailable(LlmUse.KEYWORD_EXPANSION))
    }

    @Test
    @DisplayName("운영자의 실호출 확인은 token만 기록하고 호출 결과로 세지 않는다")
    fun recordOnlyTokensOfProbe() = runBlocking {
        llm.enqueueSummary()

        // 요약 형식의 응답이라 키워드 확장으로는 해석되지 않음
        assertFailsWith<LlmProviderException> { config.llmProviderAdminPort(guards, clock).probe(MODEL) }

        assertEquals(10.0, tokens(LlmUse.KEYWORD_EXPANSION, "input"))
        assertTrue(registry.get(AiMetricContract.LLM_CALL).counters().all { it.count() == 0.0 })
    }

    /** 요약과 키워드 확장의 후보 모델이 다른 설정으로 가드를 조립하는 함수. */
    private fun guardsOf(summaryModelBudget: Int = 8_192, expansionModelBudget: Int = 8_192): List<GuardedLlmModel> {
        val split = AiTestFixture.llmProperties(
            models = mapOf(
                MODEL to AiTestFixture.modelProperties(inputBudget = AiTestFixture.inputBudget(summaryModelBudget)),
                EXPANSION_MODEL to AiTestFixture.modelProperties(inputBudget = AiTestFixture.inputBudget(expansionModelBudget))
            ),
            uses = mapOf(
                LlmUse.STORY_SUMMARY to LlmProperties.UseProperties(listOf(MODEL)),
                LlmUse.KEYWORD_EXPANSION to LlmProperties.UseProperties(listOf(EXPANSION_MODEL))
            )
        )

        return config.guardedLlmModels(
            properties = split,
            circuitBreakerRegistry = LlmCircuitBreakerConfig().llmCircuitBreakerRegistry(split),
            providerHoldRegistry = config.providerHoldRegistry(),
            jsonMapper = JsonMapper.builder().build(),
            metrics = LlmMetrics(SimpleMeterRegistry()),
            clock = clock
        )
    }

    private fun calls(use: LlmUse, result: String, failureCode: String): Double {
        return registry.get(AiMetricContract.LLM_CALL)
            .tags("model", MODEL.name, "use", use.name, "result", result, "failure_code", failureCode)
            .counter()
            .count()
    }

    private fun tokens(use: LlmUse, type: String): Double {
        return registry.get(AiMetricContract.LLM_TOKENS).tags("model", MODEL.name, "use", use.name, "type", type).counter().count()
    }

    private fun blocked(reason: String): Double {
        return registry.get(AiMetricContract.LLM_MODEL_BLOCKED).tags("model", MODEL.name, "reason", reason).gauge().value()
    }

    private fun candidatesAvailable(use: LlmUse): Double {
        return registry.get(AiMetricContract.LLM_CANDIDATES_AVAILABLE).tags("use", use.name).gauge().value()
    }

    private companion object {
        val MODEL = LlmModel.OLLAMA_QWEN3_9B
        val EXPANSION_MODEL = LlmModel.MISTRAL_SMALL_2603
    }
}
