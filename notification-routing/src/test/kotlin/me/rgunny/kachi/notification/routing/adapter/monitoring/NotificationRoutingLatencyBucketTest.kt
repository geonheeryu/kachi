package me.rgunny.kachi.notification.routing.adapter.monitoring

import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import me.rgunny.kachi.notification.routing.domain.RoutingJobKind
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
import kotlin.test.assertTrue

@DisplayName("라우팅 지연 timer의 SLO bucket")
class NotificationRoutingLatencyBucketTest {

    private val registry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT).apply {
        config().meterFilter(PropertiesMeterFilter(applicationMetricsProperties()))
    }
    private val metrics = NotificationRoutingMetrics(registry)

    @Test
    @DisplayName("지연 bucket이 경계 일곱과 +Inf로 나오고 경계 안의 값만 센다")
    fun exposeDelayBuckets() {
        metrics.recordRoutingDelay(Duration.ofSeconds(45))

        val buckets = samples().filter { it.startsWith("kachi_notification_routing_delay_seconds_bucket{") }
            .associate { sample -> le(sample) to sample.substringAfterLast(' ').toDouble() }

        assertEquals(setOf("1.0", "5.0", "10.0", "30.0", "60.0", "300.0", "1800.0", "+Inf"), buckets.keys)
        assertEquals(0.0, buckets.getValue("30.0"))
        assertEquals(1.0, buckets.getValue("60.0"))
    }

    @Test
    @DisplayName("라우팅 처리 시간 timer는 bucket을 내지 않는다")
    fun keepDurationTimerWithoutBuckets() {
        metrics.recordInvalidRoutingMessage(RoutingJobKind.SUMMARY, Duration.ofMillis(300))

        val samples = samples()
        assertTrue(samples.any { it.startsWith("kachi_notification_routing_duration_seconds_count{") })
        assertTrue(samples.none { it.startsWith("kachi_notification_routing_duration_seconds_bucket") })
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

    private fun samples(): List<String> = registry.scrape().lines().filter { it.isNotBlank() && !it.startsWith("#") }

    private fun le(sample: String): String = sample.substringAfter("le=\"").substringBefore("\"")
}
