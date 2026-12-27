package me.rgunny.kachi.notification.service.adapter.inbound.scheduler

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import me.rgunny.kachi.notification.application.port.inbound.outbox.MeasureNotificationOutboxBacklogUseCase
import me.rgunny.kachi.notification.service.adapter.monitoring.NotificationServiceMetricContract.Names
import me.rgunny.kachi.notification.service.adapter.monitoring.OutboxBacklogMetrics
import me.rgunny.kachi.notification.service.fake.StubMeasureNotificationOutboxBacklogUseCase
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.NOW
import me.rgunny.kachi.notification.service.support.MutableClock
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.runner.ApplicationContextRunner

@DisplayName("NotificationOutboxBacklogScheduler")
class NotificationOutboxBacklogSchedulerTest {

    private val clock = MutableClock(NOW)
    private val registry = SimpleMeterRegistry()
    private val useCase = StubMeasureNotificationOutboxBacklogUseCase()
    private val scheduler = NotificationOutboxBacklogScheduler(useCase, OutboxBacklogMetrics(registry, clock))

    @Test
    @DisplayName("측정값을 gauge recorder에 넘긴다")
    fun recordMeasuredBacklog() {
        useCase.backlog = NotificationServiceTestFixture.outboxBacklog(deadCount = 2)

        scheduler.measure()

        assertEquals(2.0, gauge(Names.OUTBOX_DEAD_COUNT))
    }

    @Test
    @DisplayName("측정이 실패하면 마지막 측정값을 유지해 경과 시간이 계속 늘어난다")
    fun keepLastValueWhenMeasurementFails() {
        useCase.backlog = NotificationServiceTestFixture.outboxBacklog(oldestPendingAt = NOW.minusSeconds(60))
        scheduler.measure()
        useCase.failure = IllegalStateException("mongo down")
        clock.advance(Duration.ofSeconds(30))

        scheduler.measure()

        assertEquals(90.0, gauge(Names.OUTBOX_PENDING_OLDEST_AGE))
        assertEquals(NOW.epochSecond.toDouble(), gauge(Names.OUTBOX_BACKLOG_LAST_SUCCESS_TIMESTAMP))
    }

    @Test
    @DisplayName("첫 측정이 실패하면 값을 내지 않는다")
    fun exposeNothingWhenFirstMeasurementFails() {
        useCase.failure = IllegalStateException("mongo down")

        scheduler.measure()

        assertTrue(registry.meters.isEmpty())
    }

    @Test
    @DisplayName("취소는 잡지 않고 전파한다")
    fun propagateCancellation() {
        useCase.failure = CancellationException("cancelled")

        assertFailsWith<CancellationException> { scheduler.measure() }
    }

    @Test
    @DisplayName("발행 작업을 꺼도 측정 작업은 등록된다")
    fun registerWhenPublishSchedulerDisabled() {
        ApplicationContextRunner()
            .withUserConfiguration(NotificationOutboxPublishScheduler::class.java)
            .withUserConfiguration(NotificationOutboxBacklogScheduler::class.java)
            .withBean(MeasureNotificationOutboxBacklogUseCase::class.java, { useCase })
            .withBean(OutboxBacklogMetrics::class.java, { OutboxBacklogMetrics(registry, clock) })
            .withPropertyValues("kachi.notification.outbox.scheduler.enabled=false")
            .run { context ->
                assertThat(context).doesNotHaveBean(NotificationOutboxPublishScheduler::class.java)
                assertThat(context).hasSingleBean(NotificationOutboxBacklogScheduler::class.java)
            }
    }

    private fun gauge(name: String): Double {
        return registry.get(name).gauge().value()
    }
}
