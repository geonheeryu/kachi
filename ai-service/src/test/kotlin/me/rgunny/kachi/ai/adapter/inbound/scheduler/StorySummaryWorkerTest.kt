package me.rgunny.kachi.ai.adapter.inbound.scheduler

import ch.qos.logback.classic.Level
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.time.withTimeout
import kotlinx.coroutines.yield
import me.rgunny.kachi.ai.adapter.monitoring.AiMetricContract
import me.rgunny.kachi.ai.adapter.monitoring.StorySummaryMetrics
import me.rgunny.kachi.ai.application.port.inbound.summary.model.StorySummaryOutcome
import me.rgunny.kachi.ai.fake.ScriptedSummarizeDueStoryUseCase
import me.rgunny.kachi.ai.support.RecordingLogAppender
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("StorySummaryWorker")
class StorySummaryWorkerTest {

    private val limit = Duration.ofSeconds(10)
    private val registry = SimpleMeterRegistry()

    private fun worker(
        useCase: ScriptedSummarizeDueStoryUseCase,
        concurrency: Int = 1,
        shutdownGrace: Duration = limit
    ): StorySummaryWorker {
        return StorySummaryWorker(
            summarizeDueStoryUseCase = useCase,
            metrics = StorySummaryMetrics(registry),
            settings = StorySummaryWorkerSettings(
                pollDelay = Duration.ofSeconds(5),
                initialDelay = Duration.ZERO,
                concurrency = concurrency,
                shutdownGrace = shutdownGrace
            )
        )
    }

    /** 한 번이라도 센 결과와 그 횟수. */
    private fun recordedResults(): Map<String, Double> {
        return registry.get(AiMetricContract.STORY_SUMMARY).counters()
            .filter { it.count() > 0 }
            .associate { it.id.getTag(AiMetricContract.TAG_RESULT).orEmpty() to it.count() }
    }

    @Test
    @DisplayName("맡을 story가 없을 때까지 이어서 요약한다")
    fun drainUntilNothingDue() = runBlocking {
        val nothingDue = CompletableDeferred<Unit>()
        val useCase = ScriptedSummarizeDueStoryUseCase { call ->
            if (call <= 2) {
                StorySummaryOutcome.VERSION_CREATED
            } else {
                nothingDue.complete(Unit)
                null
            }
        }
        val worker = worker(useCase)

        worker.start()
        worker.wake()
        withTimeout(limit) { nothingDue.await() }
        worker.stop()

        assertEquals(3, useCase.callCount)
        assertEquals(mapOf(AiMetricContract.SUMMARY_CREATED to 2.0), recordedResults())
        assertFalse(worker.isRunning)
    }

    @Test
    @DisplayName("일시 실패로 미뤘거나 예외가 나면 그 자리를 비우고 다음 주기에 다시 시작한다")
    fun leaveSlotAfterFailure() = runBlocking {
        val replied = List(3) { CompletableDeferred<Unit>() }
        val useCase = ScriptedSummarizeDueStoryUseCase { call ->
            replied[call - 1].complete(Unit)
            when (call) {
                1 -> StorySummaryOutcome.POSTPONED
                2 -> throw IllegalStateException("mongo down")
                else -> null
            }
        }
        val worker = worker(useCase)
        worker.start()

        val errors = RecordingLogAppender.attachTo(StorySummaryWorker::class).use { appender ->
            replied.forEach { reply ->
                withTimeout(limit) {
                    while (!reply.isCompleted) {
                        worker.wake()
                        yield()
                    }
                }
            }
            worker.stop()
            appender.messagesAt(Level.ERROR)
        }

        assertEquals(listOf("Story summary worker failed and will retry at the next poll"), errors)
        assertEquals(mapOf(AiMetricContract.SUMMARY_POSTPONED to 1.0, AiMetricContract.SUMMARY_ERROR to 1.0), recordedResults())
    }

    @Test
    @DisplayName("요약이 도는 동안에는 빈 자리만큼만 더 맡고, 깨우는 쪽은 끝나기를 기다리지 않는다")
    fun limitConcurrency() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val both = CountDownLatch(2)
        val useCase = ScriptedSummarizeDueStoryUseCase {
            both.countDown()
            release.await()
            null
        }
        val worker = worker(useCase, concurrency = 2)
        worker.start()

        repeat(5) { worker.wake() }
        assertTrue(both.await(limit.toSeconds(), TimeUnit.SECONDS))
        worker.wake()

        assertEquals(2, useCase.callCount)
        release.complete(Unit)
        worker.stop()
        assertEquals(2, useCase.maxActive)
    }

    @Test
    @DisplayName("종료하면 새로 맡지 않고 진행 중인 요약이 끝나기를 유예까지 기다린다")
    fun waitForRunningOnStop() {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val stopped = CountDownLatch(1)
        val useCase = ScriptedSummarizeDueStoryUseCase {
            started.complete(Unit)
            release.await()
            StorySummaryOutcome.VERSION_CREATED
        }
        val worker = worker(useCase)
        worker.start()
        worker.wake()
        runBlocking { withTimeout(limit) { started.await() } }

        worker.stop { stopped.countDown() }
        assertTrue(worker.isRunning)
        release.complete(Unit)

        assertTrue(stopped.await(limit.toSeconds(), TimeUnit.SECONDS))
        assertEquals(1, useCase.callCount)
        worker.wake()
        assertEquals(1, useCase.callCount)
    }

    @Test
    @DisplayName("유예 안에 끝나지 않은 요약은 취소하고, 다시 시작하면 새로 맡는다")
    fun cancelAfterGrace() = runBlocking {
        val started = List(2) { CompletableDeferred<Unit>() }
        val cancelled = CompletableDeferred<Unit>()
        val useCase = ScriptedSummarizeDueStoryUseCase { call ->
            started[call - 1].complete(Unit)
            if (call == 1) {
                try {
                    awaitCancellation()
                } finally {
                    cancelled.complete(Unit)
                }
            }
            null
        }
        val worker = worker(useCase, shutdownGrace = Duration.ZERO)
        worker.start()
        worker.wake()
        withTimeout(limit) { started[0].await() }

        worker.stop()
        withTimeout(limit) { cancelled.await() }
        worker.start()
        withTimeout(limit) {
            while (!started[1].isCompleted) {
                worker.wake()
                yield()
            }
        }
        worker.stop()
    }

    @Test
    @DisplayName("주기가 0이거나 자리가 하나도 없거나 유예가 음수면 설정을 만들 수 없다")
    fun rejectInvalidSettings() {
        val valid = StorySummaryWorkerSettings(
            pollDelay = Duration.ofSeconds(5),
            initialDelay = Duration.ZERO,
            concurrency = 1,
            shutdownGrace = Duration.ZERO
        )

        assertFailsWith<IllegalArgumentException> { valid.copy(pollDelay = Duration.ZERO) }
        assertFailsWith<IllegalArgumentException> { valid.copy(initialDelay = Duration.ofSeconds(-1)) }
        assertFailsWith<IllegalArgumentException> { valid.copy(concurrency = 0) }
        assertFailsWith<IllegalArgumentException> { valid.copy(shutdownGrace = Duration.ofSeconds(-1)) }
    }
}
