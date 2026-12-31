package me.rgunny.kachi.notification.routing.adapter.monitoring

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.RouteNotificationOutcome
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.RouteNotificationResult
import me.rgunny.kachi.notification.routing.domain.RoutingJobId
import me.rgunny.kachi.notification.routing.domain.RoutingJobKind
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@DisplayName("NotificationRoutingMetrics")
class NotificationRoutingMetricsTest {

    private val registry = SimpleMeterRegistry()
    private val metrics = NotificationRoutingMetrics(registry)

    @Test
    @DisplayName("routing 결과를 kind·result 태그로 기록한다")
    fun recordRoutingResults() {
        metrics.recordRouting(RoutingJobKind.SUMMARY, result(RouteNotificationOutcome.ROUTED), ELAPSED)
        metrics.recordRouting(RoutingJobKind.SUMMARY, result(RouteNotificationOutcome.SKIPPED), ELAPSED)
        metrics.recordRoutingConflict(RoutingJobKind.SUMMARY, ELAPSED)
        metrics.recordInvalidRoutingMessage(RoutingJobKind.QUARANTINE, ELAPSED)
        metrics.recordRoutingFailure(RoutingJobKind.QUARANTINE, ELAPSED)

        listOf(
            "SUMMARY" to "routed",
            "SUMMARY" to "skipped",
            "SUMMARY" to "conflict",
            "QUARANTINE" to "invalid",
            "QUARANTINE" to "failed",
        ).forEach { (kind, result) ->
            assertEquals(1.0, counter(NotificationRoutingMetricContract.Names.ROUTING, "kind", kind, "result", result))
            assertEquals(
                1L,
                registry.get(NotificationRoutingMetricContract.Names.ROUTING_DURATION)
                    .tags("kind", kind, "result", result)
                    .timer()
                    .count(),
            )
        }
        assertEquals(0.0, counter(NotificationRoutingMetricContract.Names.ROUTING, "kind", "SUMMARY", "result", "failed"))
    }

    @Test
    @DisplayName("끝난 라우팅의 대상 수를 더하고 이미 끝난 job의 수는 더하지 않는다")
    fun recordTargetsOfRoutedOnly() {
        metrics.recordRouting(RoutingJobKind.SUMMARY, result(RouteNotificationOutcome.ROUTED, target = 5), ELAPSED)
        metrics.recordRouting(RoutingJobKind.SUMMARY, result(RouteNotificationOutcome.SKIPPED, target = 5), ELAPSED)

        assertEquals(5.0, counter(NotificationRoutingMetricContract.Names.ROUTING_TARGET, "kind", "SUMMARY"))
        assertEquals(0.0, counter(NotificationRoutingMetricContract.Names.ROUTING_TARGET, "kind", "QUARANTINE"))
    }

    @ParameterizedTest
    @EnumSource(RoutingJobKind::class)
    @DisplayName("수신자가 0명인 라우팅은 routed가 아니라 no_recipient로 센다")
    fun recordNoRecipient(kind: RoutingJobKind) {
        metrics.recordRouting(kind, result(RouteNotificationOutcome.ROUTED, target = 0), ELAPSED)
        metrics.recordRouting(kind, result(RouteNotificationOutcome.SKIPPED, target = 0), ELAPSED)

        assertEquals(1.0, counter(NotificationRoutingMetricContract.Names.ROUTING, "kind", kind.name, "result", "no_recipient"))
        assertEquals(1.0, counter(NotificationRoutingMetricContract.Names.ROUTING, "kind", kind.name, "result", "skipped"))
        assertEquals(0.0, counter(NotificationRoutingMetricContract.Names.ROUTING, "kind", kind.name, "result", "routed"))
    }

    @Test
    @DisplayName("라우팅 지연을 기록하고 시계 차이로 생긴 음수는 0으로 센다")
    fun recordRoutingDelay() {
        metrics.recordRoutingDelay(Duration.ofSeconds(7))
        metrics.recordRoutingDelay(Duration.ofSeconds(-3))

        val timer = registry.get(NotificationRoutingMetricContract.Names.ROUTING_DELAY).timer()
        assertEquals(2L, timer.count())
        assertEquals(7.0, timer.totalTime(TimeUnit.SECONDS))
    }

    @Test
    @DisplayName("DLT 발행 완료를 센다")
    fun recordDlt() {
        metrics.recordDlt()
        metrics.recordDlt()

        assertEquals(2.0, counter(NotificationRoutingMetricContract.Names.ROUTING_DLT))
    }

    @Test
    @DisplayName("생성 직후 counter 시리즈 22개를 값 0으로 노출한다")
    fun registerCountersAtZero() {
        val prometheusRegistry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)
        NotificationRoutingMetrics(prometheusRegistry)

        val expected = listOf("SUMMARY", "QUARANTINE", "EXCLUSION").flatMap { kind ->
            listOf("routed", "no_recipient", "skipped", "invalid", "conflict", "failed").map { result ->
                "kachi_notification_routing_total{kind=\"$kind\",result=\"$result\"} 0.0"
            } + "kachi_notification_routing_target_total{kind=\"$kind\"} 0.0"
        } + "kachi_notification_routing_dlt_total 0.0"
        assertEquals(expected.sorted(), samples(prometheusRegistry.scrape()).sorted())
    }

    @Test
    @DisplayName("기록은 0으로 등록한 시리즈를 증가시키고 새 시리즈를 만들지 않는다")
    fun recordOnRegisteredSeries() {
        val prometheusRegistry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)
        val prometheusMetrics = NotificationRoutingMetrics(prometheusRegistry)
        val registered = counterSeries(prometheusRegistry.scrape())

        recordAll(prometheusMetrics)

        assertEquals(registered, counterSeries(prometheusRegistry.scrape()))
    }

    @Test
    @DisplayName("Micrometer 이름을 Prometheus metric 이름으로 노출한다")
    fun exposePrometheusNames() {
        val prometheusRegistry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)
        recordAll(NotificationRoutingMetrics(prometheusRegistry))

        val scrape = prometheusRegistry.scrape()
        listOf(
            "kachi_notification_routing_total",
            "kachi_notification_routing_duration_seconds_count",
            "kachi_notification_routing_target_total",
            "kachi_notification_routing_delay_seconds_count",
            "kachi_notification_routing_dlt_total",
        ).forEach { prometheusName ->
            assertTrue(scrape.contains(prometheusName), "missing Prometheus metric: $prometheusName")
        }
    }

    @Test
    @DisplayName("계약에 정한 tag key만 노출한다")
    fun exposeOnlyContractTagKeys() {
        recordAll(metrics)

        assertTagKeys(NotificationRoutingMetricContract.Names.ROUTING, setOf("kind", "result"))
        assertTagKeys(NotificationRoutingMetricContract.Names.ROUTING_DURATION, setOf("kind", "result"))
        assertTagKeys(NotificationRoutingMetricContract.Names.ROUTING_TARGET, setOf("kind"))
        assertTagKeys(NotificationRoutingMetricContract.Names.ROUTING_DELAY, emptySet())
        assertTagKeys(NotificationRoutingMetricContract.Names.ROUTING_DLT, emptySet())
    }

    private fun recordAll(target: NotificationRoutingMetrics) {
        RoutingJobKind.entries.forEach { kind ->
            target.recordRouting(kind, result(RouteNotificationOutcome.ROUTED), ELAPSED)
            target.recordRouting(kind, result(RouteNotificationOutcome.ROUTED, target = 0), ELAPSED)
            target.recordRouting(kind, result(RouteNotificationOutcome.SKIPPED), ELAPSED)
            target.recordInvalidRoutingMessage(kind, ELAPSED)
            target.recordRoutingConflict(kind, ELAPSED)
            target.recordRoutingFailure(kind, ELAPSED)
        }
        target.recordRoutingDelay(ELAPSED)
        target.recordDlt()
    }

    private fun result(outcome: RouteNotificationOutcome, target: Int = 2): RouteNotificationResult {
        return RouteNotificationResult(RoutingJobId.newId(), outcome, target, target)
    }

    private fun counter(name: String, vararg tags: String): Double {
        return registry.get(name).tags(*tags).counter().count()
    }

    private fun samples(scrape: String): List<String> {
        return scrape.lines().filter { it.isNotBlank() && !it.startsWith("#") }
    }

    private fun counterSeries(scrape: String): Set<String> {
        return samples(scrape).map { it.substringBeforeLast(' ') }.filter { it.substringBefore('{').endsWith("_total") }.toSet()
    }

    private fun assertTagKeys(name: String, expected: Set<String>) {
        val meters = registry.find(name).meters()
        assertTrue(meters.isNotEmpty(), "missing meter: $name")
        meters.forEach { meter ->
            assertEquals(expected, meter.id.tags.map { it.key }.toSet())
        }
    }

    private companion object {
        val ELAPSED: Duration = Duration.ofMillis(5)
    }
}
