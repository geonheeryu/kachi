package me.rgunny.kachi.ai.adapter.inbound.scheduler

import ch.qos.logback.classic.Level
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.adapter.monitoring.AiMetricContract
import me.rgunny.kachi.ai.adapter.monitoring.StoryBacklogMetrics
import me.rgunny.kachi.ai.config.AiSchedulerConfig
import me.rgunny.kachi.ai.config.AiStoryBacklogSchedulerProperties
import me.rgunny.kachi.ai.fake.StubMeasureStoryBacklogUseCase
import me.rgunny.kachi.ai.fixture.AiTestFixture
import me.rgunny.kachi.ai.support.MutableClock
import me.rgunny.kachi.ai.support.RecordingLogAppender
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("AiStoryBacklogScheduler")
class AiStoryBacklogSchedulerTest {

    private val clock = MutableClock()
    private val registry = SimpleMeterRegistry()
    private val useCase = StubMeasureStoryBacklogUseCase()
    private val scheduler = AiStoryBacklogScheduler(
        measureStoryBacklogUseCase = useCase,
        metrics = StoryBacklogMetrics(registry, clock),
        settings = AiSchedulerConfig().aiStoryBacklogSchedulerSettings(
            AiStoryBacklogSchedulerProperties(
                fixedDelay = Duration.ofSeconds(30),
                initialDelay = Duration.ofSeconds(15)
            )
        )
    )

    @Test
    @DisplayName("측정값을 gauge recorder에 넘긴다")
    fun recordMeasuredBacklog() = runBlocking {
        useCase.backlog = AiTestFixture.storyBacklog(quarantinedCount = 2)

        scheduler.measure()

        assertEquals(2.0, gauge(AiMetricContract.STORY_QUARANTINE_COUNT))
    }

    @Test
    @DisplayName("측정이 실패하면 warn 로그를 남기고 마지막 측정값을 유지해 경과 시간이 계속 늘어난다")
    fun keepLastValueWhenMeasurementFails() = runBlocking {
        useCase.backlog = AiTestFixture.storyBacklog(oldestPendingAt = AiTestFixture.NOW.minusSeconds(60))
        scheduler.measure()
        useCase.failure = IllegalStateException("mongo down")
        clock.advance(Duration.ofSeconds(30))

        val warnings = RecordingLogAppender.attachTo(AiStoryBacklogScheduler::class).use { appender ->
            scheduler.measure()
            appender.messagesAt(Level.WARN)
        }

        assertEquals(listOf("Story backlog measurement failed and the last measured values stay"), warnings)
        assertEquals(90.0, gauge(AiMetricContract.STORY_PENDING_OLDEST_AGE))
        assertEquals(
            AiTestFixture.NOW.epochSecond.toDouble(),
            gauge(AiMetricContract.STORY_BACKLOG_LAST_SUCCESS_TIMESTAMP)
        )
    }

    @Test
    @DisplayName("첫 측정이 실패하면 값을 내지 않는다")
    fun exposeNothingWhenFirstMeasurementFails() = runBlocking {
        useCase.failure = IllegalStateException("mongo down")

        scheduler.measure()

        assertTrue(registry.meters.isEmpty())
    }

    @Test
    @DisplayName("취소는 잡지 않고 전파한다")
    fun propagateCancellation() {
        useCase.failure = CancellationException("cancelled")

        assertFailsWith<CancellationException> { runBlocking { scheduler.measure() } }

        assertTrue(registry.meters.isEmpty())
    }

    private fun gauge(name: String): Double {
        return registry.get(name).gauge().value()
    }
}
