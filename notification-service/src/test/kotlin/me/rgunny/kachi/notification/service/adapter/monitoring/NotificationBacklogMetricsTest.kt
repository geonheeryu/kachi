package me.rgunny.kachi.notification.service.adapter.monitoring

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.notification.application.port.inbound.backlog.model.NotificationStatusBacklog
import me.rgunny.kachi.notification.service.adapter.monitoring.NotificationServiceMetricContract.Names
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.NOW
import me.rgunny.kachi.notification.service.support.MutableClock
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("NotificationBacklogMetrics")
class NotificationBacklogMetricsTest {

    private val clock = MutableClock(NOW)
    private val registry = SimpleMeterRegistry()
    private val metrics = NotificationBacklogMetrics(registry, clock)

    @Test
    @DisplayName("측정에 한 번도 성공하지 못했으면 값을 내지 않는다")
    fun exposeNothingBeforeFirstMeasurement() {
        assertTrue(registry.meters.isEmpty())
    }

    @Test
    @DisplayName("상태마다 수를 내고 경과 시간은 새 측정 없이도 읽을 때마다 늘어난다")
    fun growAgeWithoutNewMeasurement() {
        metrics.record(
            NotificationServiceTestFixture.notificationBacklog(
                requested = NotificationStatusBacklog(count = 3, oldestSince = NOW.minusSeconds(90)),
            )
        )
        clock.advance(Duration.ofSeconds(30))

        assertEquals(3.0, gauge(Names.IN_PROGRESS_COUNT, "REQUESTED"))
        assertEquals(120.0, gauge(Names.IN_PROGRESS_OLDEST_AGE, "REQUESTED"))
        assertEquals(0.0, gauge(Names.IN_PROGRESS_COUNT, "RETRY_WAIT"))
        assertEquals(0.0, gauge(Names.IN_PROGRESS_OLDEST_AGE, "RETRY_WAIT"))
    }

    @Test
    @DisplayName("변경 시각이 지금보다 뒤이면 경과 시간이 0이다")
    fun clampNegativeAge() {
        metrics.record(
            NotificationServiceTestFixture.notificationBacklog(
                requested = NotificationStatusBacklog(count = 1, oldestSince = NOW.plusSeconds(10)),
            )
        )

        assertEquals(0.0, gauge(Names.IN_PROGRESS_OLDEST_AGE, "REQUESTED"))
    }

    @Test
    @DisplayName("마지막으로 측정에 성공한 시각을 epoch 초로 낸다")
    fun exposeLastSuccessTimestamp() {
        metrics.record(NotificationServiceTestFixture.notificationBacklog(measuredAt = NOW))
        metrics.record(NotificationServiceTestFixture.notificationBacklog(measuredAt = NOW.plusSeconds(30)))

        assertEquals(
            NOW.plusSeconds(30).epochSecond.toDouble(),
            registry.get(Names.BACKLOG_LAST_SUCCESS_TIMESTAMP).gauge().value(),
        )
    }

    @Test
    @DisplayName("Prometheus에는 상태 셋의 수와 경과 시간, DEAD 수, 마지막 성공 시각이 계약 이름으로 나간다")
    fun exposePrometheusNames() {
        val prometheusRegistry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)
        NotificationBacklogMetrics(prometheusRegistry, clock)
            .record(NotificationServiceTestFixture.notificationBacklog())

        val samples = prometheusRegistry.scrape().lines().filter { it.isNotBlank() && !it.startsWith("#") }

        assertEquals(
            listOf("PROCESSING", "REQUESTED", "RETRY_WAIT").flatMap { status ->
                listOf(
                    "kachi_notification_in_progress_count{status=\"$status\"}",
                    "kachi_notification_in_progress_oldest_age_seconds{status=\"$status\"}",
                )
            }.toSet() + setOf(
                "kachi_notification_dead_count",
                "kachi_notification_backlog_last_success_timestamp_seconds",
            ),
            samples.map { it.substringBeforeLast(' ') }.toSet(),
        )
    }

    private fun gauge(name: String, status: String): Double {
        return registry.get(name).tag("status", status).gauge().value()
    }
}
