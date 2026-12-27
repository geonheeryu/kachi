package me.rgunny.kachi.notification.service.adapter.monitoring

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.NOW
import me.rgunny.kachi.notification.service.support.MutableClock
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("OutboxBacklogMetrics")
class OutboxBacklogMetricsTest {

    private val clock = MutableClock(NOW)
    private val registry = SimpleMeterRegistry()
    private val metrics = OutboxBacklogMetrics(registry, clock)

    @Test
    @DisplayName("측정에 한 번도 성공하지 못했으면 값을 내지 않는다")
    fun exposeNothingBeforeFirstMeasurement() {
        assertTrue(registry.meters.isEmpty())
    }

    @Test
    @DisplayName("경과 시간은 새 측정 없이도 읽을 때마다 늘어난다")
    fun growAgeWithoutNewMeasurement() {
        metrics.record(NotificationServiceTestFixture.outboxBacklog(oldestPendingAt = NOW.minusSeconds(90), deadCount = 2))
        assertEquals(90.0, gauge(NotificationServiceMetricContract.Names.OUTBOX_PENDING_OLDEST_AGE))

        clock.advance(Duration.ofSeconds(30))

        assertEquals(120.0, gauge(NotificationServiceMetricContract.Names.OUTBOX_PENDING_OLDEST_AGE))
        assertEquals(2.0, gauge(NotificationServiceMetricContract.Names.OUTBOX_DEAD_COUNT))
    }

    @Test
    @DisplayName("밀린 행이 없다는 측정 뒤에는 시간이 흘러도 경과 시간과 수가 0이다")
    fun exposeZeroWithoutBacklog() {
        metrics.record(NotificationServiceTestFixture.outboxBacklog(oldestPendingAt = NOW.minusSeconds(90), deadCount = 1))
        metrics.record(NotificationServiceTestFixture.outboxBacklog())
        clock.advance(Duration.ofMinutes(5))

        assertEquals(0.0, gauge(NotificationServiceMetricContract.Names.OUTBOX_PENDING_OLDEST_AGE))
        assertEquals(0.0, gauge(NotificationServiceMetricContract.Names.OUTBOX_DEAD_COUNT))
    }

    @Test
    @DisplayName("생성 시각이 지금보다 뒤이면 경과 시간이 0이다")
    fun clampNegativeAge() {
        metrics.record(NotificationServiceTestFixture.outboxBacklog(oldestPendingAt = NOW.plusSeconds(10)))

        assertEquals(0.0, gauge(NotificationServiceMetricContract.Names.OUTBOX_PENDING_OLDEST_AGE))
    }

    @Test
    @DisplayName("마지막 성공 시각은 측정한 시각이고 다음 성공까지 그대로다")
    fun exposeLastSuccessTimestamp() {
        metrics.record(NotificationServiceTestFixture.outboxBacklog(measuredAt = NOW))
        clock.advance(Duration.ofMinutes(5))

        assertEquals(NOW.epochSecond.toDouble(), gauge(NotificationServiceMetricContract.Names.OUTBOX_BACKLOG_LAST_SUCCESS_TIMESTAMP))

        metrics.record(NotificationServiceTestFixture.outboxBacklog(measuredAt = NOW.plusSeconds(300)))

        assertEquals(
            NOW.plusSeconds(300).epochSecond.toDouble(),
            gauge(NotificationServiceMetricContract.Names.OUTBOX_BACKLOG_LAST_SUCCESS_TIMESTAMP)
        )
    }

    @Test
    @DisplayName("Prometheus에는 label 없는 세 표본이 계약 이름으로 나간다")
    fun exposePrometheusNames() {
        val prometheusRegistry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)
        OutboxBacklogMetrics(prometheusRegistry, clock).record(NotificationServiceTestFixture.outboxBacklog())

        val samples = prometheusRegistry.scrape().lines().filter { it.isNotBlank() && !it.startsWith("#") }

        assertEquals(
            setOf(
                "kachi_notification_outbox_pending_oldest_age_seconds",
                "kachi_notification_outbox_dead_count",
                "kachi_notification_outbox_backlog_last_success_timestamp_seconds"
            ),
            samples.map { it.substringBefore(' ') }.toSet()
        )
    }

    private fun gauge(name: String): Double {
        return registry.get(name).gauge().value()
    }
}
