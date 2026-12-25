package me.rgunny.kachi.story.adapter.monitoring

import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import me.rgunny.kachi.story.application.port.inbound.assembly.model.AssembleStoryResult
import me.rgunny.kachi.story.domain.NewStoryLinkDecision
import me.rgunny.kachi.story.domain.inference.InferenceFailureCode
import me.rgunny.kachi.story.domain.inference.InferenceTarget
import me.rgunny.kachi.story.fixture.StoryTestFixture.NEWS_ID
import me.rgunny.kachi.story.fixture.StoryTestFixture.STORY_ID
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource
import org.springframework.boot.micrometer.metrics.autoconfigure.MetricsProperties
import org.springframework.boot.micrometer.metrics.autoconfigure.PropertiesMeterFilter
import org.springframework.core.io.ClassPathResource

/**
 * application.yaml과 local 프로파일 yaml의 SLO 경계가 추론 호출과 수집에서 조립까지의 timer에만 bucket 시리즈를 내는지 보는 테스트.
 */
@DisplayName("story timer의 SLO bucket")
class StoryLatencyBucketTest {

    @Test
    @DisplayName("application.yaml만 읽으면 bucket 줄이 경계 일곱과 +Inf이고 마지막 유한 경계가 10초다")
    fun exposeInferenceBuckets() {
        val registry = prometheusRegistry(APPLICATION_YAML)
        StoryMetrics(registry).recordInferenceCallSucceeded(InferenceTarget.EMBEDDING, INFERENCE_CALL_ELAPSED)

        val buckets = bucketSamples(registry.scrape(), "target=\"EMBEDDING\"", "result=\"success\"")

        assertEquals(8, buckets.size, buckets.joinToString("\n"))
        assertEquals(
            setOf(0.1, 0.25, 0.5, 1.0, 2.0, 5.0, 10.0, Double.POSITIVE_INFINITY),
            buckets.map { le(it) }.toSet()
        )
        assertEquals(10.0, finiteBoundaries(buckets).max())
    }

    @Test
    @DisplayName("local 프로파일 yaml을 뒤에 읽으면 bucket 줄이 열이고 15초와 30초 경계가 있다")
    fun exposeLocalInferenceBuckets() {
        val registry = prometheusRegistry(APPLICATION_YAML, LOCAL_PROFILE_YAML)
        StoryMetrics(registry).recordInferenceCallSucceeded(InferenceTarget.EMBEDDING, INFERENCE_CALL_ELAPSED)

        val buckets = bucketSamples(registry.scrape(), "target=\"EMBEDDING\"", "result=\"success\"")

        assertEquals(10, buckets.size, buckets.joinToString("\n"))
        assertEquals(
            setOf(0.1, 0.25, 0.5, 1.0, 2.0, 5.0, 10.0, 15.0, 30.0, Double.POSITIVE_INFINITY),
            buckets.map { le(it) }.toSet()
        )
        assertTrue(finiteBoundaries(buckets).containsAll(listOf(15.0, 30.0)))
    }

    @Test
    @DisplayName("local 프로파일 yaml을 뒤에 읽어도 수집에서 조립까지의 경계는 5초에서 1시간까지 여덟이다")
    fun exposeAssemblyDelayBuckets() {
        val registry = prometheusRegistry(APPLICATION_YAML, LOCAL_PROFILE_YAML)
        StoryMetrics(registry)

        val buckets = samples(registry.scrape()).filter { it.startsWith("kachi_story_assembly_delay_seconds_bucket{") }

        assertEquals(
            setOf(5.0, 10.0, 30.0, 60.0, 300.0, 600.0, 1800.0, 3600.0, Double.POSITIVE_INFINITY),
            buckets.map { le(it) }.toSet()
        )
    }

    @Test
    @DisplayName("서킷이 막은 호출도 not_permitted로 경계 수만큼 bucket 줄을 낸다")
    fun exposeNotPermittedBuckets() {
        val registry = prometheusRegistry(APPLICATION_YAML)
        StoryMetrics(registry).recordInferenceCallFailed(
            InferenceTarget.JUDGE,
            InferenceFailureCode.INFERENCE_NOT_PERMITTED,
            Duration.ZERO
        )

        val buckets = bucketSamples(registry.scrape(), "target=\"JUDGE\"", "result=\"not_permitted\"")

        assertEquals(8, buckets.size, buckets.joinToString("\n"))
    }

    @Test
    @DisplayName("story 지표 가운데 bucket 줄을 내는 이름은 추론 호출과 수집에서 조립까지의 timer 둘이다")
    fun keepOtherMetersWithoutBuckets() {
        val registry = prometheusRegistry(APPLICATION_YAML, LOCAL_PROFILE_YAML)
        recordEveryMeter(StoryMetrics(registry))

        val bucketNames = samples(registry.scrape())
            .filter { it.startsWith("kachi_story_") }
            .map { it.substringBefore('{').substringBefore(' ') }
            .filter { it.endsWith("_bucket") }
            .toSet()

        assertEquals(setOf("kachi_story_inference_call_duration_seconds_bucket", "kachi_story_assembly_delay_seconds_bucket"), bucketNames)
    }

    @Test
    @DisplayName("클라이언트 계산 분위수를 내지 않는다")
    fun exposeNoClientPercentiles() {
        val registry = prometheusRegistry(APPLICATION_YAML, LOCAL_PROFILE_YAML)
        recordEveryMeter(StoryMetrics(registry))

        val scrape = registry.scrape()

        assertFalse(scrape.contains("quantile="), scrape)
    }

    private fun recordEveryMeter(metrics: StoryMetrics) {
        metrics.recordAssembly(
            AssembleStoryResult(
                newsId = NEWS_ID,
                storyId = STORY_ID,
                decision = NewStoryLinkDecision(candidateStoryId = null, similarity = null),
                replayed = false,
                storyArticleCount = 2
            ),
            ASSEMBLY_DELAY
        )
        metrics.recordInvalidAssemblyMessage()
        metrics.recordInferenceCallSucceeded(InferenceTarget.EMBEDDING, INFERENCE_CALL_ELAPSED)
        metrics.recordInferenceCallFailed(
            InferenceTarget.JUDGE,
            InferenceFailureCode.INFERENCE_NOT_PERMITTED,
            Duration.ZERO
        )
        metrics.registerInferenceCircuit(InferenceTarget.EMBEDDING) { false }
    }

    private fun prometheusRegistry(vararg yamlResources: String): PrometheusMeterRegistry {
        val registry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)
        registry.config().meterFilter(PropertiesMeterFilter(metricsProperties(*yamlResources)))

        return registry
    }

    /**
     * [yamlResources]를 순서대로 읽어 묶은 `management.metrics` 값을 돌려준다.
     *
     * 뒤에 읽은 파일의 같은 key가 앞의 값을 덮는다.
     */
    private fun metricsProperties(vararg yamlResources: String): MetricsProperties {
        val factory = YamlPropertiesFactoryBean()
        factory.setResources(*yamlResources.map { ClassPathResource(it) }.toTypedArray())
        val yaml = requireNotNull(factory.getObject()) { "${yamlResources.joinToString()}을 읽지 못했습니다" }
        val source = MapConfigurationPropertySource(
            // yaml의 ${ENV:default} 자리표시를 기본값으로 바꾼 값
            yaml.entries.associate { (key, value) -> key.toString() to value.toString().replace(Regex("\\$\\{[^:}]*:([^}]*)}"), "$1") }
        )

        return Binder(source).bind("management.metrics", MetricsProperties::class.java).get()
    }

    private fun bucketSamples(scrape: String, vararg labels: String): List<String> {
        return samples(scrape).filter { sample ->
            sample.startsWith("kachi_story_inference_call_duration_seconds_bucket{") && labels.all { sample.contains(it) }
        }
    }

    private fun finiteBoundaries(buckets: List<String>): List<Double> {
        return buckets.map { le(it) }.filter { it.isFinite() }
    }

    private fun le(sample: String): Double {
        val value = requireNotNull(LE_LABEL.find(sample)) { "le label이 없습니다: $sample" }.groupValues[1]

        return if (value == "+Inf") Double.POSITIVE_INFINITY else value.toDouble()
    }

    private fun samples(scrape: String): List<String> {
        return scrape.lines().filter { it.isNotBlank() && !it.startsWith("#") }
    }

    private companion object {
        const val APPLICATION_YAML = "application.yaml"
        const val LOCAL_PROFILE_YAML = "application-local.yaml"
        val INFERENCE_CALL_ELAPSED: Duration = Duration.ofMillis(300)
        val ASSEMBLY_DELAY: Duration = Duration.ofSeconds(42)
        val LE_LABEL = Regex("le=\"([^\"]+)\"")
    }
}
