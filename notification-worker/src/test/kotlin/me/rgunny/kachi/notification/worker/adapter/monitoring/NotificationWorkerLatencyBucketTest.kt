package me.rgunny.kachi.notification.worker.adapter.monitoring

import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import me.rgunny.kachi.notification.application.port.outbound.sender.model.SendNotificationResult
import me.rgunny.kachi.notification.domain.NotificationChannel
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource
import org.springframework.boot.micrometer.metrics.autoconfigure.MetricsProperties
import org.springframework.boot.micrometer.metrics.autoconfigure.PropertiesMeterFilter
import org.springframework.core.io.ClassPathResource
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@DisplayName("worker timer의 SLO bucket")
class NotificationWorkerLatencyBucketTest {

    private val registry = prometheusRegistry()
    private val metrics = NotificationWorkerMetrics(registry)

    @Test
    @DisplayName("성공한 발송의 bucket 줄이 경계 여섯과 +Inf로 나오고 경계 안의 값만 센다")
    fun exposeSenderBuckets() {
        metrics.recordSender(NotificationChannel.SLACK, SendNotificationResult.Success(), SENDER_ELAPSED)

        val buckets = bucketSamples("kachi_notification_sender_duration_seconds", "channel=\"SLACK\"", "result=\"success\"")

        assertEquals(7, buckets.size, buckets.joinToString("\n"))
        assertEquals(setOf(0.1, 0.25, 0.5, 1.0, 2.0, 5.0, Double.POSITIVE_INFINITY), buckets.map { le(it) }.toSet())
        assertEquals(0.0, bucketValue(buckets, 1.0))
        assertEquals(1.0, bucketValue(buckets, 2.0))
    }

    @Test
    @DisplayName("도착까지 걸린 시간의 timer 둘은 뜰 때부터 채널마다 bucket 줄을 낸다")
    fun exposeArrivalBuckets() {
        val request = bucketSamples("kachi_notification_request_to_arrival_delay_seconds", "channel=\"SLACK\"")
        val collect = bucketSamples("kachi_notification_collect_to_arrival_delay_seconds", "channel=\"SLACK\"")

        assertEquals(
            setOf(1.0, 2.0, 5.0, 10.0, 30.0, 60.0, 300.0, 600.0, 1800.0, Double.POSITIVE_INFINITY),
            request.map { le(it) }.toSet(),
        )
        assertEquals(
            setOf(300.0, 600.0, 1800.0, 3600.0, 5400.0, 7200.0, 10800.0, 21600.0, 43200.0, Double.POSITIVE_INFINITY),
            collect.map { le(it) }.toSet(),
        )
    }

    @Test
    @DisplayName("dispatch timer는 bucket 줄을 내지 않는다")
    fun keepDispatchTimerWithoutBuckets() {
        metrics.recordSender(NotificationChannel.SLACK, SendNotificationResult.Success(), SENDER_ELAPSED)
        metrics.recordInvalidDispatchPayload(DISPATCH_ELAPSED)

        val samples = samples(registry.scrape())

        assertTrue(
            samples.any { it.startsWith("kachi_notification_dispatch_duration_seconds_count{") },
            samples.joinToString("\n")
        )
        assertTrue(
            samples.none { it.startsWith("kachi_notification_dispatch_duration_seconds_bucket") },
            samples.joinToString("\n")
        )
    }

    @Test
    @DisplayName("클라이언트 계산 분위수를 내지 않는다")
    fun exposeNoClientPercentiles() {
        metrics.recordSender(NotificationChannel.SLACK, SendNotificationResult.Success(), SENDER_ELAPSED)
        metrics.recordInvalidDispatchPayload(DISPATCH_ELAPSED)

        val scrape = registry.scrape()

        assertFalse(scrape.contains("quantile="), scrape)
    }

    private fun prometheusRegistry(): PrometheusMeterRegistry {
        val registry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)
        registry.config().meterFilter(PropertiesMeterFilter(applicationMetricsProperties()))

        return registry
    }

    private fun applicationMetricsProperties(): MetricsProperties {
        val factory = YamlPropertiesFactoryBean()
        factory.setResources(ClassPathResource("application.yaml"))
        val yaml = requireNotNull(factory.getObject()) { "application.yaml을 읽지 못했습니다" }
        val metricsKeys = yaml.entries
            .associate { (key, value) -> key.toString() to value.toString() }
            .filterKeys { it.startsWith("management.metrics.") }

        return Binder(MapConfigurationPropertySource(metricsKeys)).bind("management.metrics", MetricsProperties::class.java).get()
    }

    private fun bucketSamples(name: String, vararg labels: String): List<String> {
        return samples(registry.scrape()).filter { sample ->
            sample.startsWith("${name}_bucket{") && labels.all { sample.contains(it) }
        }
    }

    private fun bucketValue(buckets: List<String>, le: Double): Double {
        return buckets.single { le(it) == le }.substringAfterLast(' ').toDouble()
    }

    private fun le(sample: String): Double {
        val value = requireNotNull(LE_LABEL.find(sample)) { "le label이 없습니다: $sample" }.groupValues[1]

        return if (value == "+Inf") Double.POSITIVE_INFINITY else value.toDouble()
    }

    private fun samples(scrape: String): List<String> {
        return scrape.lines().filter { it.isNotBlank() && !it.startsWith("#") }
    }

    private companion object {
        val SENDER_ELAPSED: Duration = Duration.ofMillis(1500)
        val DISPATCH_ELAPSED: Duration = Duration.ofMillis(300)
        val LE_LABEL = Regex("le=\"([^\"]+)\"")
    }
}
