package me.rgunny.kachi.ai.adapter.inbound.story

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.adapter.monitoring.AiMetricContract
import me.rgunny.kachi.ai.adapter.monitoring.StorySummaryMetrics
import me.rgunny.kachi.ai.application.port.inbound.story.model.SummarizeDueStoriesCommand
import me.rgunny.kachi.ai.application.port.inbound.story.model.SummarizeDueStoriesResult
import me.rgunny.kachi.ai.application.port.outbound.lock.model.AiExecutionLock
import me.rgunny.kachi.ai.application.port.outbound.lock.model.ExecutionLockOutcome
import me.rgunny.kachi.ai.fake.BlockingSummarizeDueStoriesUseCase
import me.rgunny.kachi.ai.fake.FakeExecutionLockPort
import me.rgunny.kachi.ai.fake.RecordingSummarizeDueStoriesUseCase
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

@DisplayName("AiStorySummaryExecutor")
class AiStorySummaryExecutorTest {

    private val command = SummarizeDueStoriesCommand(maxStories = 20)
    private val registry = SimpleMeterRegistry()
    private val metrics = StorySummaryMetrics(registry)

    @Test
    @DisplayName("lock을 얻으면 유스케이스를 한 번 부르고 그 결과를 돌려준다")
    fun summarizeOnceUnderLock() = runBlocking {
        val useCase = RecordingSummarizeDueStoriesUseCase()
        useCase.result = SummarizeDueStoriesResult(due = 3, created = 2, skipped = 1, failed = 0, aborted = false)
        val executor = AiStorySummaryExecutor(useCase, AiTestFixture.executionLock(), metrics)

        val result = executor.execute(command)

        val started = assertIs<AiStorySummaryStarted>(result)
        assertEquals(useCase.result, started.result)
        assertEquals(listOf(command), useCase.commands)
        assertEquals(mapOf("completed" to 1.0), recordedTicks())
    }

    @Test
    @DisplayName("모델 전부가 막혀 중단된 tick은 aborted로 기록한다")
    fun recordAbortedTick() = runBlocking {
        val useCase = RecordingSummarizeDueStoriesUseCase()
        useCase.result = SummarizeDueStoriesResult(due = 3, created = 0, skipped = 2, failed = 1, aborted = true)
        val executor = AiStorySummaryExecutor(useCase, AiTestFixture.executionLock(), metrics)

        executor.execute(command)

        assertEquals(mapOf("aborted" to 1.0), recordedTicks())
    }

    @Test
    @DisplayName("취소된 tick은 기록하지 않고 취소를 전파한다")
    fun doNotRecordCancelledTick() {
        val useCase = RecordingSummarizeDueStoriesUseCase()
        useCase.failure = CancellationException("cancelled")
        val executor = AiStorySummaryExecutor(useCase, AiTestFixture.executionLock(), metrics)

        assertFailsWith<CancellationException> { runBlocking { executor.execute(command) } }

        assertEquals(emptyMap(), recordedTicks())
    }

    @Test
    @DisplayName("lock을 확인할 수 없으면 story 요약 lock의 실패 원인을 돌려주고 요약을 실행하지 않는다")
    fun doNotSummarizeWhenLockIsUnavailable() = runBlocking {
        val useCase = RecordingSummarizeDueStoriesUseCase()
        val cause = IllegalStateException("lock 저장소 장애")
        val lock = FakeExecutionLockPort(ExecutionLockOutcome.Unavailable(cause))
        val executor = AiStorySummaryExecutor(useCase, lock, metrics)

        val result = executor.execute(command)

        val unavailable = assertIs<AiStorySummaryLockUnavailable>(result)
        assertEquals(cause, unavailable.cause)
        assertEquals(AiExecutionLock.STORY_SUMMARY, lock.requestedTarget)
        assertEquals(0, useCase.commands.size)
        assertEquals(mapOf("lock_unavailable" to 1.0), recordedTicks())
    }

    @Test
    @DisplayName("실행 중인 tick이 있으면 중복 요청을 건너뛰고 앞선 tick의 시작 시각을 돌려준다")
    fun skipWhenTickIsAlreadyRunning() = runBlocking {
        val useCase = BlockingSummarizeDueStoriesUseCase()
        val executor = AiStorySummaryExecutor(useCase, AiTestFixture.executionLock(), metrics)

        val firstExecution = async { executor.execute(command) }
        useCase.started.await()

        val secondExecution = executor.execute(command)
        useCase.release.complete(Unit)

        val alreadyRunning = assertIs<AiStorySummaryAlreadyRunning>(secondExecution)
        assertEquals(AiTestFixture.NOW, alreadyRunning.runningSummary.startedAt)
        assertIs<AiStorySummaryStarted>(firstExecution.await())
        assertEquals(1, useCase.executeCount)
        assertEquals(mapOf("already_running" to 1.0, "completed" to 1.0), recordedTicks())
    }

    @Test
    @DisplayName("유스케이스가 실패하면 예외를 전파하고 lock을 풀어 다음 요청을 실행한다")
    fun releaseLockAfterFailure() = runBlocking {
        val useCase = RecordingSummarizeDueStoriesUseCase()
        val executor = AiStorySummaryExecutor(useCase, AiTestFixture.executionLock(), metrics)
        useCase.failure = IllegalStateException("mongo down")

        assertFailsWith<IllegalStateException> { executor.execute(command) }
        useCase.failure = null
        val next = executor.execute(command)

        assertIs<AiStorySummaryStarted>(next)
        assertEquals(2, useCase.commands.size)
        assertEquals(mapOf("error" to 1.0, "completed" to 1.0), recordedTicks())
    }

    private fun recordedTicks(): Map<String, Double> {
        return registry.get(AiMetricContract.STORY_SUMMARY_RUN).counters()
            .filter { it.count() > 0.0 }
            .associate { it.id.getTag("result").orEmpty() to it.count() }
    }
}
