package me.rgunny.kachi.ai.adapter.monitoring

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.ai.application.port.inbound.story.model.FailedStorySummaryResult
import me.rgunny.kachi.ai.application.port.inbound.story.model.SkippedStorySummaryResult
import me.rgunny.kachi.ai.application.port.inbound.story.model.StorySummarySkipReason
import me.rgunny.kachi.ai.domain.run.AiFailureReason
import me.rgunny.kachi.ai.domain.summary.StoryDevelopmentKind
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("StorySummaryMetrics")
class StorySummaryMetricsTest {

    private val registry = SimpleMeterRegistry()
    private val metrics = StorySummaryMetrics(registry)

    @Test
    @DisplayName("생성하면 모든 결과와 이유의 counter가 0으로 있다")
    fun registerAllCountersAtZero() {
        val summaries = registry.get(AiMetricContract.STORY_SUMMARY).counters()
        val versions = registry.get(AiMetricContract.STORY_SUMMARY_VERSIONS).counters()
        val ticks = registry.get(AiMetricContract.STORY_SUMMARY_RUN).counters()

        assertEquals(1 + StorySummarySkipReason.entries.size + AiFailureReason.entries.size, summaries.size)
        assertEquals(StoryDevelopmentKind.entries.size * StoryDevelopmentKind.entries.size, versions.size)
        assertEquals(
            setOf("completed", "aborted", "already_running", "lock_unavailable", "error"),
            ticks.map { it.id.getTag("result") }.toSet()
        )
        assertTrue((summaries + versions + ticks).all { it.count() == 0.0 })
        assertEquals(0, delay().count())
    }

    @Test
    @DisplayName("만든 버전은 저장한 종류와 판정한 종류로 세고 기사가 기다린 시간을 기록한다")
    fun recordCreated() {
        metrics.recordSummary(
            AiTestFixture.createdResult(
                developmentKind = StoryDevelopmentKind.NO_CHANGE,
                judgedKind = StoryDevelopmentKind.DEVELOPMENT,
                earliestAttachedAt = AiTestFixture.NOW.minus(Duration.ofMinutes(65)),
                createdAt = AiTestFixture.NOW
            )
        )

        assertEquals(1.0, summaries("created", "NONE"))
        assertEquals(1.0, versions(kind = "NO_CHANGE", judged = "DEVELOPMENT"))
        assertEquals(0.0, versions(kind = "DEVELOPMENT", judged = "DEVELOPMENT"))
        assertEquals(1, delay().count())
        assertEquals(65.0, delay().totalTime(TimeUnit.MINUTES))
    }

    @Test
    @DisplayName("버전 시각이 기사 시각보다 앞서면 기다린 시간은 0이다")
    fun clampNegativeDelay() {
        metrics.recordSummary(
            AiTestFixture.createdResult(
                earliestAttachedAt = AiTestFixture.NOW.plusSeconds(2),
                createdAt = AiTestFixture.NOW
            )
        )

        assertEquals(1, delay().count())
        assertEquals(0.0, delay().totalTime(TimeUnit.SECONDS))
    }

    @Test
    @DisplayName("건너뛴 요약은 이유마다 세고 버전과 기다린 시간은 세지 않는다")
    fun recordSkipped() {
        StorySummarySkipReason.entries.forEach { reason ->
            metrics.recordSummary(SkippedStorySummaryResult(reason))

            assertEquals(1.0, summaries("skipped", reason.name), reason.name)
        }

        assertTrue(registry.get(AiMetricContract.STORY_SUMMARY_VERSIONS).counters().all { it.count() == 0.0 })
        assertEquals(0, delay().count())
    }

    @Test
    @DisplayName("실패는 결과로 끝난 것과 예외로 끝난 것을 같은 counter에 이유마다 센다")
    fun recordFailed() {
        metrics.recordSummary(FailedStorySummaryResult(AiFailureReason.CLIENT_ERROR, quarantined = true))
        metrics.recordSummaryFailed(AiFailureReason.CLIENT_ERROR)
        metrics.recordSummaryFailed(AiFailureReason.PROVIDER_UNAVAILABLE)

        assertEquals(2.0, summaries("failed", "CLIENT_ERROR"))
        assertEquals(1.0, summaries("failed", "PROVIDER_UNAVAILABLE"))
    }

    @Test
    @DisplayName("tick의 결과 다섯을 따로 센다")
    fun recordRuns() {
        metrics.recordRunFinished(aborted = false)
        metrics.recordRunFinished(aborted = true)
        metrics.recordRunAlreadyRunning()
        metrics.recordRunLockUnavailable()
        metrics.recordRunError()

        assertEquals(
            mapOf("completed" to 1.0, "aborted" to 1.0, "already_running" to 1.0, "lock_unavailable" to 1.0, "error" to 1.0),
            registry.get(AiMetricContract.STORY_SUMMARY_RUN).counters().associate { it.id.getTag("result").orEmpty() to it.count() }
        )
    }

    @Test
    @DisplayName("지표마다 계약의 tag key만 단다")
    fun exposeOnlyContractTagKeys() {
        assertTagKeys(AiMetricContract.STORY_SUMMARY, setOf("result", "reason"))
        assertTagKeys(AiMetricContract.STORY_SUMMARY_VERSIONS, setOf("kind", "judged"))
        assertTagKeys(AiMetricContract.STORY_SUMMARY_RUN, setOf("result"))
        assertTagKeys(AiMetricContract.STORY_SUMMARY_DELAY, emptySet())
    }

    @Test
    @DisplayName("Prometheus 이름으로 노출한다")
    fun exposePrometheusNames() {
        val prometheusRegistry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)
        StorySummaryMetrics(prometheusRegistry)

        val scrape = prometheusRegistry.scrape()
        listOf(
            "kachi_ai_story_summary_total{",
            "kachi_ai_story_summary_versions_total{",
            "kachi_ai_story_summary_run_total{",
            "kachi_ai_story_summary_delay_seconds_count "
        ).forEach { name -> assertTrue(scrape.contains("\n$name"), "missing Prometheus metric: $name") }
    }

    private fun summaries(result: String, reason: String): Double {
        return registry.get(AiMetricContract.STORY_SUMMARY).tags("result", result, "reason", reason).counter().count()
    }

    private fun versions(kind: String, judged: String): Double {
        return registry.get(AiMetricContract.STORY_SUMMARY_VERSIONS).tags("kind", kind, "judged", judged).counter().count()
    }

    private fun delay() = registry.get(AiMetricContract.STORY_SUMMARY_DELAY).timer()

    private fun assertTagKeys(name: String, expected: Set<String>) {
        registry.get(name).meters().forEach { meter ->
            assertEquals(expected, meter.id.tags.map { it.key }.toSet(), meter.id.toString())
        }
    }
}
