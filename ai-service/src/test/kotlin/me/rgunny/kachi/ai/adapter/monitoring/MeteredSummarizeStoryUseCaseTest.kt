package me.rgunny.kachi.ai.adapter.monitoring

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.application.port.inbound.story.model.FailedStorySummaryResult
import me.rgunny.kachi.ai.application.port.inbound.story.model.SkippedStorySummaryResult
import me.rgunny.kachi.ai.application.port.inbound.story.model.StorySummarySkipReason
import me.rgunny.kachi.ai.application.port.inbound.story.model.SummarizeStoryCommand
import me.rgunny.kachi.ai.domain.llm.LlmFailureCode
import me.rgunny.kachi.ai.domain.run.AiFailureReason
import me.rgunny.kachi.ai.fake.RecordingSummarizeStoryUseCase
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("MeteredSummarizeStoryUseCase")
class MeteredSummarizeStoryUseCaseTest {

    private val registry = SimpleMeterRegistry()
    private val delegate = RecordingSummarizeStoryUseCase()
    private val useCase = MeteredSummarizeStoryUseCase(delegate, StorySummaryMetrics(registry))
    private val command = SummarizeStoryCommand(storyId = AiTestFixture.STORY_ID)

    @Test
    @DisplayName("결과 셋을 기록하고 받은 결과를 그대로 돌려준다")
    fun recordResults() = runBlocking {
        val results = listOf(
            AiTestFixture.createdResult(),
            SkippedStorySummaryResult(StorySummarySkipReason.SUPERSEDED),
            FailedStorySummaryResult(AiFailureReason.INVALID_RESPONSE, quarantined = false)
        )
        delegate.results += results

        results.forEach { expected -> assertSame(expected, useCase.summarize(command)) }

        assertEquals(List(3) { command }, delegate.commands)
        assertEquals(
            mapOf(
                ("created" to "NONE") to 1.0,
                ("skipped" to "SUPERSEDED") to 1.0,
                ("failed" to "INVALID_RESPONSE") to 1.0
            ),
            recorded()
        )
    }

    @Test
    @DisplayName("LLM 예외는 실패 코드에 대응하는 이유로 기록하고 그대로 던진다")
    fun recordLlmFailure() {
        val failure = AiTestFixture.llmProviderException(LlmFailureCode.LLM_NOT_PERMITTED)
        delegate.failure = failure

        val thrown = assertFailsWith<Exception> { runBlocking { useCase.summarize(command) } }

        assertSame(failure, thrown)
        assertEquals(mapOf(("failed" to "PROVIDER_UNAVAILABLE") to 1.0), recorded())
    }

    @Test
    @DisplayName("LLM이 아닌 예외는 UNKNOWN으로 기록하고 그대로 던진다")
    fun recordUnknownFailure() {
        val failure = IllegalStateException("mongo down")
        delegate.failure = failure

        val thrown = assertFailsWith<IllegalStateException> { runBlocking { useCase.summarize(command) } }

        assertSame(failure, thrown)
        assertEquals(mapOf(("failed" to "UNKNOWN") to 1.0), recorded())
    }

    @Test
    @DisplayName("취소는 기록하지 않고 전파한다")
    fun propagateCancellation() {
        delegate.failure = CancellationException("cancelled")

        assertFailsWith<CancellationException> { runBlocking { useCase.summarize(command) } }

        assertEquals(emptyMap(), recorded())
    }

    private fun recorded(): Map<Pair<String, String>, Double> {
        return registry.get(AiMetricContract.STORY_SUMMARY).counters()
            .filter { it.count() > 0.0 }
            .associate { (it.id.getTag("result").orEmpty() to it.id.getTag("reason").orEmpty()) to it.count() }
    }
}
