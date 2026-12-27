package me.rgunny.kachi.ai.adapter.monitoring

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("DltMetrics")
class DltMetricsTest {

    private val registry = SimpleMeterRegistry()
    private val metrics = DltMetrics(registry)

    @Test
    @DisplayName("생성 직후 0이고 보낸 메시지마다 1씩 오른다")
    fun countEveryMessage() {
        assertEquals(0.0, count())

        repeat(2) { metrics.recordDlt() }

        assertEquals(2.0, count())
    }

    @Test
    @DisplayName("Prometheus 이름으로 노출하고 tag를 달지 않는다")
    fun exposePrometheusName() {
        val prometheusRegistry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)
        DltMetrics(prometheusRegistry)

        assertTrue(prometheusRegistry.scrape().contains("\nkachi_ai_dlt_total 0.0"))
    }

    private fun count(): Double = registry.get(AiMetricContract.DLT).counter().count()
}
