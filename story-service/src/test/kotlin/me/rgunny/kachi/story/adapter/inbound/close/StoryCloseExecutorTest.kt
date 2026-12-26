package me.rgunny.kachi.story.adapter.inbound.close

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.story.adapter.monitoring.StoryMetricContract
import me.rgunny.kachi.story.adapter.monitoring.StoryMetrics
import me.rgunny.kachi.story.application.port.inbound.close.CloseIdleStoriesUseCase
import me.rgunny.kachi.story.application.port.inbound.close.model.CloseIdleStoriesResult
import me.rgunny.kachi.story.application.port.outbound.lock.model.AlreadyHeldExecutionLockOutcome
import me.rgunny.kachi.story.application.port.outbound.lock.model.ExecutionLockHolder
import me.rgunny.kachi.story.application.port.outbound.lock.model.StoryExecutionLock
import me.rgunny.kachi.story.application.port.outbound.lock.model.UnavailableExecutionLockOutcome
import me.rgunny.kachi.story.fake.FakeExecutionLockPort
import me.rgunny.kachi.story.fixture.StoryTestFixture
import me.rgunny.kachi.story.fixture.StoryTestFixture.NOW
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("StoryCloseExecutor")
class StoryCloseExecutorTest {
    private val registry = SimpleMeterRegistry()

    @Test
    @DisplayName("lock을 얻으면 닫기를 실행하고 결과를 돌려준다")
    fun executeWhenLockAcquired() = runBlocking {
        val useCase = CountingCloseIdleStoriesUseCase()
        val executor = StoryCloseExecutor(useCase, StoryTestFixture.executionLock(), StoryMetrics(registry))

        val execution = executor.execute()

        assertEquals(1, useCase.callCount)
        assertIs<CompletedStoryCloseExecution>(execution)
        assertEquals(useCase.result, execution.result)
    }

    @Test
    @DisplayName("다른 닫기가 실행 중이면 건너뛴다")
    fun skipWhenAlreadyRunning() = runBlocking {
        val useCase = CountingCloseIdleStoriesUseCase()
        val lock = FakeExecutionLockPort(
            AlreadyHeldExecutionLockOutcome(ExecutionLockHolder(acquiredAt = NOW, owner = "other"))
        )
        val executor = StoryCloseExecutor(useCase, lock, StoryMetrics(registry))

        val execution = executor.execute()

        assertEquals(0, useCase.callCount)
        assertIs<AlreadyRunningStoryCloseExecution>(execution)
        assertEquals(NOW, execution.holder.acquiredAt)
        assertEquals(StoryExecutionLock.STORY_CLOSE, lock.requestedTarget)
    }

    @Test
    @DisplayName("lock을 확인할 수 없으면 시작하지 않고 원인을 돌려준다")
    fun reportCauseWhenLockUnavailable() = runBlocking {
        val useCase = CountingCloseIdleStoriesUseCase()
        val cause = IllegalStateException("lock store unavailable")
        val executor = StoryCloseExecutor(useCase, FakeExecutionLockPort(UnavailableExecutionLockOutcome(cause)), StoryMetrics(registry))

        val execution = executor.execute()

        assertEquals(0, useCase.callCount)
        assertIs<UnavailableStoryCloseExecution>(execution)
        assertEquals(cause, execution.cause)
    }

    @Test
    @DisplayName("끝난 닫기의 결과 수를 closed, conflicted, index_delete_failed에 더한다")
    fun recordCloseResult() = runBlocking {
        StoryCloseExecutor(CountingCloseIdleStoriesUseCase(), StoryTestFixture.executionLock(), StoryMetrics(registry)).execute()

        assertEquals(3.0, resultCount(StoryMetricContract.CLOSE_CLOSED))
        assertEquals(1.0, runCount(StoryMetricContract.RUN_COMPLETED))
        assertEquals(1.0, resultCount(StoryMetricContract.CLOSE_CONFLICTED))
        assertEquals(2.0, resultCount(StoryMetricContract.CLOSE_INDEX_DELETE_FAILED))
    }

    @Test
    @DisplayName("건너뛴 닫기는 story 수를 더하지 않고 건너뛴 이유를 센다")
    fun recordSkippedRun() = runBlocking {
        val held = FakeExecutionLockPort(
            AlreadyHeldExecutionLockOutcome(ExecutionLockHolder(acquiredAt = NOW, owner = "other"))
        )
        val unavailable = FakeExecutionLockPort(UnavailableExecutionLockOutcome(IllegalStateException("lock store unavailable")))

        StoryCloseExecutor(CountingCloseIdleStoriesUseCase(), held, StoryMetrics(registry)).execute()
        StoryCloseExecutor(CountingCloseIdleStoriesUseCase(), unavailable, StoryMetrics(registry)).execute()

        assertEquals(0.0, registry.get(StoryMetricContract.CLOSE).counters().sumOf { it.count() })
        assertEquals(1.0, runCount(StoryMetricContract.RUN_ALREADY_RUNNING))
        assertEquals(1.0, runCount(StoryMetricContract.RUN_LOCK_UNAVAILABLE))
        assertEquals(0.0, runCount(StoryMetricContract.RUN_COMPLETED))
    }

    @Test
    @DisplayName("예외로 끝난 닫기를 error로 세고 같은 예외를 던진다")
    fun recordErrorAndRethrow() = runBlocking {
        val failure = IllegalStateException("store unavailable")
        val executor = StoryCloseExecutor(FailingCloseIdleStoriesUseCase(failure), StoryTestFixture.executionLock(), StoryMetrics(registry))

        val thrown = assertFailsWith<IllegalStateException> { executor.execute() }

        assertEquals(failure.message, thrown.message)
        assertEquals(1.0, runCount(StoryMetricContract.RUN_ERROR))
        assertEquals(0.0, runCount(StoryMetricContract.RUN_COMPLETED))
    }

    @Test
    @DisplayName("취소된 닫기는 error로 세지 않는다")
    fun recordNothingWhenCancelled() = runBlocking {
        val executor = StoryCloseExecutor(
            FailingCloseIdleStoriesUseCase(CancellationException("shutdown")), StoryTestFixture.executionLock(), StoryMetrics(registry)
        )

        assertFailsWith<CancellationException> { executor.execute() }

        assertEquals(0.0, runCount(StoryMetricContract.RUN_ERROR))
    }

    private fun runCount(result: String): Double {
        return registry.get(StoryMetricContract.CLOSE_RUN).tags(StoryMetricContract.TAG_RESULT, result).counter().count()
    }

    private fun resultCount(result: String): Double? {
        return registry.find(StoryMetricContract.CLOSE).tags(StoryMetricContract.TAG_RESULT, result).counter()?.count()
    }
}

/** 호출 수를 세고 고정 결과를 돌려주는 닫기 유스케이스. */
private class CountingCloseIdleStoriesUseCase : CloseIdleStoriesUseCase {
    val result = CloseIdleStoriesResult(
        threshold = NOW.minus(Duration.ofHours(48)),
        closedCount = 3,
        conflictedCount = 1,
        indexDeleteFailureCount = 2
    )

    var callCount: Int = 0
        private set

    override suspend fun closeIdleStories(): CloseIdleStoriesResult {
        callCount += 1

        return result
    }
}

/** 늘 [failure]로 끝나는 닫기 유스케이스. */
private class FailingCloseIdleStoriesUseCase(private val failure: Exception) : CloseIdleStoriesUseCase {

    override suspend fun closeIdleStories(): CloseIdleStoriesResult {
        throw failure
    }
}
