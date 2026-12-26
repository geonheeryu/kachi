package me.rgunny.kachi.ai.adapter.monitoring

import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import java.time.Duration
import kotlin.test.assertEquals
import me.rgunny.kachi.ai.domain.llm.LlmModel
import me.rgunny.kachi.ai.domain.llm.LlmUse
import me.rgunny.kachi.ai.support.YamlMeterFilter
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("LLM 호출 timer의 bucket")
class LlmLatencyBucketTest {

    @Test
    @DisplayName("기본 yaml의 마지막 경계는 원격 후보의 timeout인 10초다")
    fun exposeDefaultBuckets() {
        assertEquals(listOf(0.5, 1.0, 2.0, 5.0, 8.0, 10.0), boundaries("application.yaml"))
    }

    @Test
    @DisplayName("local yaml의 마지막 경계는 Ollama 후보의 timeout인 150초다")
    fun exposeLocalBuckets() {
        assertEquals(
            listOf(0.5, 1.0, 2.0, 5.0, 8.0, 10.0, 30.0, 60.0, 120.0, 150.0),
            boundaries("application.yaml", "application-local.yaml")
        )
    }

    private fun boundaries(vararg yamlResources: String): List<Double> {
        val registry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)
        registry.config().meterFilter(YamlMeterFilter.of(*yamlResources))
        LlmMetrics(registry).recordCallSucceeded(LlmModel.GROQ_QWEN3_27B, LlmUse.STORY_SUMMARY, Duration.ofMillis(300))

        return registry.scrape().lines()
            .filter { it.startsWith("kachi_ai_llm_call_duration_seconds_bucket{") }
            .map { it.substringAfter("le=\"").substringBefore('"') }
            .filter { it != "+Inf" }
            .map { it.toDouble() }
    }
}
