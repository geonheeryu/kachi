package me.rgunny.kachi.ai.adapter.outbound.llm

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.adapter.monitoring.AiMetricContract
import me.rgunny.kachi.ai.adapter.monitoring.LlmMetrics
import me.rgunny.kachi.ai.application.exception.LlmProviderException
import me.rgunny.kachi.ai.domain.llm.LlmFailureCode
import me.rgunny.kachi.ai.domain.llm.LlmModel
import me.rgunny.kachi.ai.domain.llm.TokenUsage
import me.rgunny.kachi.ai.domain.llm.LlmUse
import me.rgunny.kachi.ai.fake.FakeLlmCompletionClient
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper

@DisplayName("MeteredLlmCompletionClient")
class MeteredLlmCompletionClientTest {

    private val registry = SimpleMeterRegistry()

    @Test
    @DisplayName("응답을 그대로 돌려주고 token을 요청한 모델과 용도로 더한다")
    fun recordTokensOfRequestedModel() = runBlocking {
        val completion = FakeLlmCompletionClient.completionOf(
            text = "{}",
            servedModel = "served-by-provider",
            usage = TokenUsage(inputTokens = 30, outputTokens = 7)
        )

        val returned = metered(FakeLlmCompletionClient(completion)).complete(REQUEST)

        assertSame(completion, returned)
        assertEquals(30.0, tokens("input"))
        assertEquals(7.0, tokens("output"))
        assertEquals(0.0, usageUnknown())
        assertTrue(registry.meters.none { meter -> meter.id.tags.any { it.value == "served-by-provider" } })
    }

    @Test
    @DisplayName("사용량을 보고하지 않은 응답을 센다")
    fun countUnreportedUsage() = runBlocking {
        val completion = FakeLlmCompletionClient.completionOf(text = "{}", usageReported = false)

        metered(FakeLlmCompletionClient(completion)).complete(REQUEST)

        assertEquals(1.0, usageUnknown())
        assertEquals(0.0, tokens("input"))
    }

    @Test
    @DisplayName("응답의 해석에 실패한 호출도 token을 더한다")
    fun recordTokensOfUnparsableResponse() = runBlocking {
        val completion = FakeLlmCompletionClient.completionOf(
            text = "not a json",
            usage = TokenUsage(inputTokens = 30, outputTokens = 7)
        )
        val model = PromptingLlmModel(
            client = metered(FakeLlmCompletionClient(completion)),
            jsonMapper = JsonMapper.builder().build(),
            model = MODEL
        )

        assertFailsWith<LlmProviderException> { model.expandKeyword(AiTestFixture.keyword(), 3) }

        assertEquals(30.0, tokens("input"))
        assertEquals(7.0, tokens("output"))
    }

    @Test
    @DisplayName("전송 실패는 같은 예외를 던지고 token을 더하지 않는다")
    fun skipTokensOfFailedCall() = runBlocking {
        val failure = AiTestFixture.llmProviderException(LlmFailureCode.LLM_TIMEOUT)

        val thrown = assertFailsWith<LlmProviderException> {
            metered(FakeLlmCompletionClient(failure = failure)).complete(REQUEST)
        }

        assertSame(failure, thrown)
        assertEquals(0.0, tokens("input"))
        assertEquals(0.0, usageUnknown())
    }

    private fun metered(delegate: LlmCompletionClient): MeteredLlmCompletionClient {
        val metrics = LlmMetrics(registry).apply { registerUsage(MODEL, LlmUse.KEYWORD_EXPANSION) }

        return MeteredLlmCompletionClient(delegate = delegate, model = MODEL, metrics = metrics)
    }

    private fun tokens(type: String): Double {
        return registry.get(AiMetricContract.LLM_TOKENS).tags("model", MODEL.name, "use", LlmUse.KEYWORD_EXPANSION.name, "type", type).counter().count()
    }

    private fun usageUnknown(): Double {
        return registry.get(AiMetricContract.LLM_USAGE_UNKNOWN).tags("model", MODEL.name).counter().count()
    }

    private companion object {
        val MODEL = LlmModel.GROQ_QWEN3_27B
        val REQUEST = LlmCompletionRequest(use = LlmUse.KEYWORD_EXPANSION, system = "system", user = "{}", maxOutputTokens = 64)
    }
}
