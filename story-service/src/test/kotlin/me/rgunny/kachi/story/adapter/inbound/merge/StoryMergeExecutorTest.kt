package me.rgunny.kachi.story.adapter.inbound.merge

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.story.adapter.monitoring.StoryMetricContract
import me.rgunny.kachi.story.adapter.monitoring.StoryMetrics
import me.rgunny.kachi.story.application.port.inbound.merge.MergeOpenStoriesUseCase
import me.rgunny.kachi.story.application.port.inbound.merge.model.MergeOpenStoriesResult
import me.rgunny.kachi.story.application.port.outbound.lock.model.AlreadyHeldExecutionLockOutcome
import me.rgunny.kachi.story.application.port.outbound.lock.model.ExecutionLockHolder
import me.rgunny.kachi.story.application.port.outbound.lock.model.StoryExecutionLock
import me.rgunny.kachi.story.application.port.outbound.lock.model.UnavailableExecutionLockOutcome
import me.rgunny.kachi.story.fake.FakeExecutionLockPort
import me.rgunny.kachi.story.fixture.StoryTestFixture
import me.rgunny.kachi.story.fixture.StoryTestFixture.NOW
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("StoryMergeExecutor")
class StoryMergeExecutorTest {
    private val registry = SimpleMeterRegistry()

    @Test
    @DisplayName("lock을 얻으면 병합을 실행하고 결과를 돌려준다")
    fun executeWhenLockAcquired() = runBlocking {
        val useCase = CountingMergeOpenStoriesUseCase()
        val executor = StoryMergeExecutor(useCase, StoryTestFixture.executionLock(), StoryMetrics(registry))

        val execution = executor.execute()

        assertEquals(1, useCase.callCount)
        assertIs<CompletedStoryMergeExecution>(execution)
        assertEquals(useCase.result, execution.result)
    }

    @Test
    @DisplayName("다른 병합이 실행 중이면 건너뛴다")
    fun skipWhenAlreadyRunning() = runBlocking {
        val useCase = CountingMergeOpenStoriesUseCase()
        val lock = FakeExecutionLockPort(
            AlreadyHeldExecutionLockOutcome(ExecutionLockHolder(acquiredAt = NOW, owner = "other"))
        )
        val executor = StoryMergeExecutor(useCase, lock, StoryMetrics(registry))

        val execution = executor.execute()

        assertEquals(0, useCase.callCount)
        assertIs<AlreadyRunningStoryMergeExecution>(execution)
        assertEquals(NOW, execution.holder.acquiredAt)
        assertEquals(StoryExecutionLock.STORY_MERGE, lock.requestedTarget)
    }

    @Test
    @DisplayName("lock을 확인할 수 없으면 시작하지 않고 원인을 돌려준다")
    fun reportCauseWhenLockUnavailable() = runBlocking {
        val useCase = CountingMergeOpenStoriesUseCase()
        val cause = IllegalStateException("lock store unavailable")
        val executor = StoryMergeExecutor(useCase, FakeExecutionLockPort(UnavailableExecutionLockOutcome(cause)), StoryMetrics(registry))

        val execution = executor.execute()

        assertEquals(0, useCase.callCount)
        assertIs<UnavailableStoryMergeExecution>(execution)
        assertEquals(cause, execution.cause)
    }

    @Test
    @DisplayName("끝난 병합의 결과 수를 merged, conflicted, index_reassign_failed에 더한다")
    fun recordMergeResult() = runBlocking {
        StoryMergeExecutor(CountingMergeOpenStoriesUseCase(), StoryTestFixture.executionLock(), StoryMetrics(registry)).execute()

        assertEquals(3.0, resultCount(StoryMetricContract.MERGE_MERGED))
        assertEquals(1.0, runCount(StoryMetricContract.RUN_COMPLETED))
        assertEquals(1.0, resultCount(StoryMetricContract.MERGE_CONFLICTED))
        assertEquals(2.0, resultCount(StoryMetricContract.MERGE_INDEX_REASSIGN_FAILED))
    }

    @Test
    @DisplayName("건너뛴 병합은 story 수를 더하지 않고 건너뛴 까닭을 센다")
    fun recordSkippedRun() = runBlocking {
        val held = FakeExecutionLockPort(
            AlreadyHeldExecutionLockOutcome(ExecutionLockHolder(acquiredAt = NOW, owner = "other"))
        )
        val unavailable = FakeExecutionLockPort(UnavailableExecutionLockOutcome(IllegalStateException("lock store unavailable")))

        StoryMergeExecutor(CountingMergeOpenStoriesUseCase(), held, StoryMetrics(registry)).execute()
        StoryMergeExecutor(CountingMergeOpenStoriesUseCase(), unavailable, StoryMetrics(registry)).execute()

        assertEquals(0.0, registry.get(StoryMetricContract.MERGE).counters().sumOf { it.count() })
        assertEquals(1.0, runCount(StoryMetricContract.RUN_ALREADY_RUNNING))
        assertEquals(1.0, runCount(StoryMetricContract.RUN_LOCK_UNAVAILABLE))
        assertEquals(0.0, runCount(StoryMetricContract.RUN_COMPLETED))
    }

    @Test
    @DisplayName("예외로 끝난 병합을 error로 세고 같은 예외를 던진다")
    fun recordErrorAndRethrow() = runBlocking {
        val failure = IllegalStateException("store unavailable")
        val executor = StoryMergeExecutor(FailingMergeOpenStoriesUseCase(failure), StoryTestFixture.executionLock(), StoryMetrics(registry))

        val thrown = assertFailsWith<IllegalStateException> { executor.execute() }

        assertEquals(failure.message, thrown.message)
        assertEquals(1.0, runCount(StoryMetricContract.RUN_ERROR))
        assertEquals(0.0, runCount(StoryMetricContract.RUN_COMPLETED))
    }

    @Test
    @DisplayName("취소된 병합은 error로 세지 않는다")
    fun recordNothingWhenCancelled() = runBlocking {
        val executor = StoryMergeExecutor(
            FailingMergeOpenStoriesUseCase(CancellationException("shutdown")), StoryTestFixture.executionLock(), StoryMetrics(registry)
        )

        assertFailsWith<CancellationException> { executor.execute() }

        assertEquals(0.0, runCount(StoryMetricContract.RUN_ERROR))
    }

    private fun runCount(result: String): Double {
        return registry.get(StoryMetricContract.MERGE_RUN).tags(StoryMetricContract.TAG_RESULT, result).counter().count()
    }

    private fun resultCount(result: String): Double? {
        return registry.find(StoryMetricContract.MERGE).tags(StoryMetricContract.TAG_RESULT, result).counter()?.count()
    }
}

/** 호출 수를 세고 고정 결과를 돌려주는 병합 유스케이스. */
private class CountingMergeOpenStoriesUseCase : MergeOpenStoriesUseCase {
    val result = MergeOpenStoriesResult(
        scannedCount = 5,
        mergedCount = 3,
        conflictedCount = 1,
        indexReassignFailureCount = 2
    )

    var callCount: Int = 0
        private set

    override suspend fun mergeOpenStories(): MergeOpenStoriesResult {
        callCount += 1

        return result
    }
}

/** 늘 [failure]로 끝나는 병합 유스케이스. */
private class FailingMergeOpenStoriesUseCase(private val failure: Exception) : MergeOpenStoriesUseCase {

    override suspend fun mergeOpenStories(): MergeOpenStoriesResult {
        throw failure
    }
}
