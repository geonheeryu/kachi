package me.rgunny.kachi.ai.adapter.outbound.llm

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.adapter.monitoring.AiMetricContract
import me.rgunny.kachi.ai.adapter.monitoring.LlmMetrics
import me.rgunny.kachi.ai.application.exception.LlmProviderException
import me.rgunny.kachi.ai.domain.llm.LlmFailureCode
import me.rgunny.kachi.ai.domain.llm.LlmModel
import me.rgunny.kachi.ai.fake.FakeLlmProviderCandidate
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("MeteredLlmModel")
class MeteredLlmModelTest {

    private val registry = SimpleMeterRegistry()
    private val delegate = FakeLlmProviderCandidate(MODEL)
    private val metered = MeteredLlmModel(delegate = delegate, metrics = LlmMetrics(registry))

    @Test
    @DisplayName("story 요약의 결과를 그대로 돌려주고 STORY_SUMMARY의 성공으로 기록한다")
    fun recordSuccessfulSummary() = runBlocking {
        val result = metered.summarizeStory(KEYWORDS, null, ARTICLES)

        assertEquals(delegate.name, result.metadata.model)
        assertEquals(1.0, calls("STORY_SUMMARY", "success", "NONE"))
        assertEquals(1L, durations("STORY_SUMMARY", "success"))
    }

    @Test
    @DisplayName("키워드 확장의 결과를 그대로 돌려주고 KEYWORD_EXPANSION의 성공으로 기록한다")
    fun recordSuccessfulExpansion() = runBlocking {
        val result = metered.expandKeyword(AiTestFixture.keyword(), 3)

        assertEquals(delegate.name, result.metadata.model)
        assertEquals(1.0, calls("KEYWORD_EXPANSION", "success", "NONE"))
        assertEquals(1L, durations("KEYWORD_EXPANSION", "success"))
    }

    @Test
    @DisplayName("요약 준비는 위임 대상의 plan을 주고 그 실행 단위의 호출도 기록한다")
    fun recordPreparedSummary() = runBlocking {
        val prepared = metered.prepareStorySummary()

        prepared.summarize(KEYWORDS, null, ARTICLES)

        assertEquals(delegate.prepareStorySummary().plan, prepared.plan)
        assertEquals(1.0, calls("STORY_SUMMARY", "success", "NONE"))
    }

    @Test
    @DisplayName("LLM 실패는 같은 예외를 던지고 그 코드로 기록한다")
    fun recordFailure() = runBlocking {
        val failure = AiTestFixture.llmProviderException(LlmFailureCode.LLM_TIMEOUT)
        delegate.failures += failure

        val thrown = assertFailsWith<LlmProviderException> { metered.summarizeStory(KEYWORDS, null, ARTICLES) }

        assertSame(failure, thrown)
        assertEquals(1.0, calls("STORY_SUMMARY", "failed", "LLM_TIMEOUT"))
        assertEquals(1L, durations("STORY_SUMMARY", "failed"))
    }

    @Test
    @DisplayName("차단된 호출은 not_permitted로 기록한다")
    fun recordBlockedCall() = runBlocking {
        delegate.blockedBy = "open"

        assertFailsWith<LlmProviderException> { metered.summarizeStory(KEYWORDS, null, ARTICLES) }

        assertEquals(0, delegate.callCount)
        assertEquals(1.0, calls("STORY_SUMMARY", "not_permitted", "LLM_NOT_PERMITTED"))
    }

    @Test
    @DisplayName("LLM 실패가 아닌 예외는 같은 예외를 던지고 LLM_UNKNOWN_ERROR로 기록한다")
    fun recordUnexpectedFailure() = runBlocking {
        val failure = IllegalStateException("broken")
        delegate.failures += failure

        val thrown = assertFailsWith<IllegalStateException> { metered.expandKeyword(AiTestFixture.keyword(), 3) }

        assertSame(failure, thrown)
        assertEquals(1.0, calls("KEYWORD_EXPANSION", "failed", "LLM_UNKNOWN_ERROR"))
    }

    @Test
    @DisplayName("취소는 기록하지 않고 그대로 던진다")
    fun propagateCancellationWithoutRecording() = runBlocking {
        delegate.failures += CancellationException("shutting down")

        assertFailsWith<CancellationException> { metered.summarizeStory(KEYWORDS, null, ARTICLES) }

        assertTrue(registry.meters.isEmpty())
    }

    @Test
    @DisplayName("가용성과 차단 사유는 위임 대상의 것이다")
    fun delegateAvailability() {
        assertTrue(metered.isLikelyAvailable(AiTestFixture.NOW))

        delegate.blockedBy = "open"

        assertFalse(metered.isLikelyAvailable(AiTestFixture.NOW))
        assertEquals("open", metered.blockedReason(AiTestFixture.NOW))
        assertEquals(MODEL, metered.model)
    }

    private fun calls(use: String, result: String, failureCode: String): Double? {
        return registry.find(AiMetricContract.LLM_CALL)
            .tags("model", MODEL.name, "use", use, "result", result, "failure_code", failureCode)
            .counter()
            ?.count()
    }

    private fun durations(use: String, result: String): Long? {
        return registry.find(AiMetricContract.LLM_CALL_DURATION)
            .tags("model", MODEL.name, "use", use, "result", result)
            .timer()
            ?.count()
    }

    private companion object {
        val MODEL = LlmModel.MISTRAL_SMALL_2603
        val KEYWORDS = listOf(AiTestFixture.keyword())
        val ARTICLES = listOf(AiTestFixture.storySummaryArticle())
    }
}
