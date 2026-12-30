package me.rgunny.kachi.ai.adapter.monitoring

import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import kotlin.test.assertEquals
import me.rgunny.kachi.ai.support.YamlMeterFilter
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("요약 대기 timer의 bucket")
class StorySummaryDelayBucketTest {

    @Test
    @DisplayName("1분부터 6시간까지이고 요약 주기 5분, 첫 대기 10분, 버전 간격 30분, 최대 대기 60분에 경계가 있다")
    fun exposeBuckets() {
        val registry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)
        registry.config().meterFilter(YamlMeterFilter.of("application.yaml"))
        StorySummaryMetrics(registry)

        val boundaries = registry.scrape().lines()
            .filter { it.startsWith("kachi_ai_story_summary_delay_seconds_bucket{") }
            .map { it.substringAfter("le=\"").substringBefore('"') }
            .filter { it != "+Inf" }
            .map { it.toDouble() / SECONDS_PER_MINUTE }

        assertEquals(listOf(1.0, 5.0, 10.0, 30.0, 60.0, 90.0, 120.0, 180.0, 360.0), boundaries)
    }

    private companion object {
        const val SECONDS_PER_MINUTE = 60.0
    }
}
