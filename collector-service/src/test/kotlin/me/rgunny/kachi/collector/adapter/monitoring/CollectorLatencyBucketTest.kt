package me.rgunny.kachi.collector.adapter.monitoring

import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import me.rgunny.kachi.collector.domain.NewsSource
import me.rgunny.kachi.collector.domain.ProviderFailureReason
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.source.ConfigurationPropertySources
import org.springframework.boot.env.YamlPropertySourceLoader
import org.springframework.boot.micrometer.metrics.autoconfigure.MetricsProperties
import org.springframework.boot.micrometer.metrics.autoconfigure.PropertiesMeterFilter
import org.springframework.core.io.ClassPathResource
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@DisplayName("provider 호출 timer의 bucket")
class CollectorLatencyBucketTest {

    private val registry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT).apply {
        config().meterFilter(PropertiesMeterFilter(applicationMetricsProperties()))
    }
    private val metrics = CollectorMetrics(registry)

    @Test
    @DisplayName("성공한 호출을 application.yaml의 경계 여섯과 +Inf로 나눠 누적해 센다")
    fun exposeSucceededCallBuckets() {
        metrics.recordProviderCallSucceeded(NewsSource.GOOGLE, Duration.ofMillis(300))

        assertEquals(
            mapOf("0.1" to 0.0, "0.25" to 0.0, "0.5" to 1.0, "1.0" to 1.0, "2.0" to 1.0, "5.0" to 1.0, "+Inf" to 1.0),
            callBuckets(result = "success")
        )
    }

    @Test
    @DisplayName("응답 제한 시간을 넘겨 실패한 호출은 +Inf에만 든다")
    fun countTimedOutCallOnlyInInfinity() {
        metrics.recordProviderCallFailed(NewsSource.GOOGLE, ProviderFailureReason.TIMEOUT, Duration.ofMillis(5_010))

        assertEquals(
            mapOf("0.1" to 0.0, "0.25" to 0.0, "0.5" to 0.0, "1.0" to 0.0, "2.0" to 0.0, "5.0" to 0.0, "+Inf" to 1.0),
            callBuckets(result = "failed")
        )
    }

    @Test
    @DisplayName("실행 시간 timer는 bucket을 내지 않는다")
    fun keepRunTimerWithoutBuckets() {
        metrics.recordRunError(Duration.ofMillis(300))

        val scrape = registry.scrape()

        assertTrue(scrape.contains("kachi_collector_run_duration_seconds_count{"), scrape)
        assertFalse(scrape.contains("kachi_collector_run_duration_seconds_bucket"), scrape)
    }

    private fun callBuckets(result: String): Map<String, Double> {
        return registry.scrape().lines()
            .filter { it.startsWith("kachi_collector_provider_call_duration_seconds_bucket{") }
            .filter { it.contains("result=\"$result\"") }
            .associate { sample ->
                sample.substringAfter("le=\"").substringBefore("\"") to sample.substringAfterLast(" ").toDouble()
            }
    }

    private fun applicationMetricsProperties(): MetricsProperties {
        val yaml = YamlPropertySourceLoader().load("application", ClassPathResource("application.yaml"))

        return Binder(ConfigurationPropertySources.from(yaml))
            .bind("management.metrics", MetricsProperties::class.java)
            .get()
    }
}
