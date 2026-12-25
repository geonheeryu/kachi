package me.rgunny.kachi.collector.adapter.inbound.collection

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.collector.adapter.monitoring.CollectorMetricContract
import me.rgunny.kachi.collector.adapter.monitoring.CollectorMetrics
import me.rgunny.kachi.collector.application.port.inbound.collection.model.CollectNewsCommand
import me.rgunny.kachi.collector.application.port.inbound.collection.CollectNewsUseCase
import me.rgunny.kachi.collector.application.port.inbound.collection.model.CollectionRunResult
import me.rgunny.kachi.collector.domain.CollectionRunId
import me.rgunny.kachi.collector.domain.CollectionRunStatus
import me.rgunny.kachi.collector.domain.CollectionTargetType
import me.rgunny.kachi.collector.domain.NewsSource
import me.rgunny.kachi.collector.application.port.outbound.lock.model.ExecutionLockOutcome
import me.rgunny.kachi.collector.fixture.CollectorTestFixture
import me.rgunny.kachi.collector.fake.FakeCollectNewsUseCase
import me.rgunny.kachi.collector.fake.FakeExecutionLockPort
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertTrue

@DisplayName("NewsCollectionExecutor")
class NewsCollectionExecutorTest {

    private val registry = SimpleMeterRegistry()
    private val metrics = CollectorMetrics(registry)

    @Test
    @DisplayName("수집 실행 중이면 중복 실행을 거절한다")
    fun rejectWhenCollectionIsAlreadyRunning() = runBlocking {
        val useCase = BlockingCollectNewsUseCase()
        val executor = NewsCollectionExecutor(useCase, CollectorTestFixture.executionLock(), metrics)
        val first = async { executor.execute(CollectNewsCommand(keywords = emptyList())) }

        useCase.started.await()
        val second = executor.execute(CollectNewsCommand(keywords = emptyList()))
        useCase.complete.complete(Unit)

        assertIs<NewsCollectionExecutionResult.AlreadyRunning>(second)
        assertEquals(CollectorTestFixture.NOW, second.runningCollection.startedAt)
        assertIs<NewsCollectionExecutionResult.Started>(first.await())
        assertEquals(1, useCase.callCount)
    }

    @Test
    @DisplayName("수집이 끝나면 다음 실행을 허용한다")
    fun releaseLockAfterCollectionFinished() = runBlocking {
        val useCase = SuccessfulCollectNewsUseCase()
        val executor = NewsCollectionExecutor(useCase, CollectorTestFixture.executionLock(), metrics)

        val first = executor.execute(CollectNewsCommand(keywords = emptyList()))
        val second = executor.execute(CollectNewsCommand(keywords = emptyList()))

        assertIs<NewsCollectionExecutionResult.Started>(first)
        assertIs<NewsCollectionExecutionResult.Started>(second)
        assertEquals(2, useCase.callCount)
    }

    @Test
    @DisplayName("lock을 확인할 수 없으면 수집을 실행하지 않는다")
    fun doNotCollectWhenLockIsUnavailable() = runBlocking {
        val useCase = SuccessfulCollectNewsUseCase()
        val cause = IllegalStateException("lock 저장소 장애")
        val executor = NewsCollectionExecutor(useCase, FakeExecutionLockPort(ExecutionLockOutcome.Unavailable(cause)), metrics)

        val result = executor.execute(CollectNewsCommand(keywords = emptyList()))

        val unavailable = assertIs<NewsCollectionExecutionResult.LockUnavailable>(result)
        assertEquals(cause, unavailable.cause)
        assertEquals(0, useCase.callCount)
    }

    @Test
    @DisplayName("끝난 실행의 결과와 provider별 수를 기록한다")
    fun recordCompletedRun() = runBlocking {
        val runResult = CollectorTestFixture.collectionRunResult(
            status = CollectionRunStatus.PARTIALLY_FAILED,
            providerResults = listOf(
                CollectorTestFixture.providerRunResult(
                    source = NewsSource.NAVER,
                    fetchedCount = 5,
                    savedCount = 3,
                    duplicateCount = 2
                )
            )
        )
        val executor = NewsCollectionExecutor(
            FakeCollectNewsUseCase { runResult },
            CollectorTestFixture.executionLock(),
            metrics
        )

        val result = executor.execute(CollectNewsCommand(keywords = emptyList()))

        assertEquals(runResult, assertIs<NewsCollectionExecutionResult.Started>(result).result)
        assertRunCount(1.0, CollectorMetricContract.RUN_PARTIALLY_FAILED)
        assertEquals(
            1,
            registry.get(CollectorMetricContract.RUN_DURATION)
                .tags(CollectorMetricContract.TAG_RESULT, CollectorMetricContract.RUN_PARTIALLY_FAILED)
                .timer()
                .count()
        )
        assertEquals(
            5.0,
            registry.get(CollectorMetricContract.ARTICLES)
                .tags(
                    CollectorMetricContract.TAG_PROVIDER, NewsSource.NAVER.name,
                    CollectorMetricContract.TAG_RESULT, CollectorMetricContract.ARTICLES_FETCHED
                )
                .counter()
                .count()
        )
    }

    @Test
    @DisplayName("실행 중이라 건너뛴 요청과 끝난 실행을 각각 기록한다")
    fun recordAlreadyRunning() = runBlocking {
        val useCase = BlockingCollectNewsUseCase()
        val executor = NewsCollectionExecutor(useCase, CollectorTestFixture.executionLock(), metrics)
        val first = async { executor.execute(CollectNewsCommand(keywords = emptyList())) }

        useCase.started.await()
        val second = executor.execute(CollectNewsCommand(keywords = emptyList()))

        assertIs<NewsCollectionExecutionResult.AlreadyRunning>(second)
        assertRunCount(1.0, CollectorMetricContract.RUN_ALREADY_RUNNING)

        useCase.complete.complete(Unit)
        assertIs<NewsCollectionExecutionResult.Started>(first.await())
        assertRunCount(1.0, CollectorMetricContract.RUN_SUCCEEDED)
    }

    @Test
    @DisplayName("lock을 확인할 수 없는 요청을 기록하고 수집을 부르지 않는다")
    fun recordLockUnavailable() = runBlocking {
        val useCase = FakeCollectNewsUseCase { CollectorTestFixture.collectionRunResult() }
        val cause = IllegalStateException("lock 저장소 장애")
        val executor = NewsCollectionExecutor(
            useCase,
            FakeExecutionLockPort(ExecutionLockOutcome.Unavailable(cause)),
            metrics
        )

        executor.execute(CollectNewsCommand(keywords = emptyList()))

        assertRunCount(1.0, CollectorMetricContract.RUN_LOCK_UNAVAILABLE)
        assertEquals(0, useCase.callCount)
    }

    @Test
    @DisplayName("수집이 예외로 끝나면 error로 기록하고 같은 예외를 던진다")
    fun recordErrorAndRethrow() = runBlocking {
        val failure = IllegalStateException("수집 실패")
        val executor = NewsCollectionExecutor(
            FakeCollectNewsUseCase { throw failure },
            CollectorTestFixture.executionLock(),
            metrics
        )

        val thrown = assertFailsWith<IllegalStateException> {
            executor.execute(CollectNewsCommand(keywords = emptyList()))
        }

        assertSame(failure, thrown)
        assertRunCount(1.0, CollectorMetricContract.RUN_ERROR)
    }

    @Test
    @DisplayName("취소는 기록하지 않고 그대로 던진다")
    fun propagateCancellationWithoutRecording() = runBlocking {
        val cancellation = CancellationException("취소")
        val executor = NewsCollectionExecutor(
            FakeCollectNewsUseCase { throw cancellation },
            CollectorTestFixture.executionLock(),
            metrics
        )

        val thrown = assertFailsWith<CancellationException> {
            executor.execute(CollectNewsCommand(keywords = emptyList()))
        }

        assertSame(cancellation, thrown)
        assertEquals(0.0, registry.get(CollectorMetricContract.RUN).counters().sumOf { it.count() })
        assertTrue(registry.find(CollectorMetricContract.RUN_DURATION).meters().isEmpty())
    }

    private fun assertRunCount(expected: Double, runResult: String) {
        assertEquals(
            expected,
            registry.get(CollectorMetricContract.RUN)
                .tags(CollectorMetricContract.TAG_RESULT, runResult)
                .counter()
                .count()
        )
    }

    private class BlockingCollectNewsUseCase : CollectNewsUseCase {
        val started = CompletableDeferred<Unit>()
        val complete = CompletableDeferred<Unit>()
        var callCount = 0

        override suspend fun collect(command: CollectNewsCommand): CollectionRunResult {
            callCount += 1
            started.complete(Unit)
            complete.await()
            return result()
        }
    }

    private class SuccessfulCollectNewsUseCase : CollectNewsUseCase {
        var callCount = 0

        override suspend fun collect(command: CollectNewsCommand): CollectionRunResult {
            callCount += 1
            return result()
        }
    }

    private companion object {
        fun result(): CollectionRunResult {
            val now = CollectorTestFixture.NOW

            return CollectionRunResult(
                id = CollectionRunId.newId(),
                targetType = CollectionTargetType.NEWS,
                status = CollectionRunStatus.SUCCEEDED,
                startedAt = now,
                finishedAt = now,
                requestedKeywords = 0,
                collectedCount = 0,
                duplicateCount = 0,
                failureCount = 0,
                failureReason = null,
                providerResults = emptyList()
            )
        }
    }
}
