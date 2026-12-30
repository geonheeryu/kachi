package me.rgunny.kachi.ai.adapter.monitoring

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.ai.fixture.AiTestFixture
import me.rgunny.kachi.ai.fixture.AiTestFixture.NOW
import me.rgunny.kachi.ai.support.MutableClock
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("StoryBacklogMetrics")
class StoryBacklogMetricsTest {

    private val clock = MutableClock()
    private val registry = SimpleMeterRegistry()
    private val metrics = StoryBacklogMetrics(registry, clock)

    @Test
    @DisplayName("측정에 한 번도 성공하지 못했으면 값을 내지 않는다")
    fun exposeNothingBeforeFirstMeasurement() {
        assertTrue(registry.meters.isEmpty())
    }

    @Test
    @DisplayName("경과 시간은 새 측정 없이도 읽을 때마다 늘어난다")
    fun growAgesWithoutNewMeasurement() {
        metrics.record(
            AiTestFixture.storyBacklog(
                oldestPendingAt = NOW.minus(Duration.ofSeconds(90)),
                quarantinedCount = 2,
                oldestQuarantinedAt = NOW.minus(Duration.ofSeconds(600)),
                oldestDueSince = NOW.minus(Duration.ofSeconds(45)),
                oldestSplitRequestedAt = NOW.minus(Duration.ofSeconds(15)),
                oldestUnreviewedExclusionAt = NOW.minus(Duration.ofSeconds(300))
            )
        )
        assertEquals(90.0, gauge(AiMetricContract.STORY_PENDING_OLDEST_AGE))
        assertEquals(600.0, gauge(AiMetricContract.STORY_QUARANTINE_OLDEST_AGE))

        clock.advance(Duration.ofSeconds(30))

        assertEquals(120.0, gauge(AiMetricContract.STORY_PENDING_OLDEST_AGE))
        assertEquals(630.0, gauge(AiMetricContract.STORY_QUARANTINE_OLDEST_AGE))
        assertEquals(75.0, gauge(AiMetricContract.STORY_SUMMARY_DUE_LAG))
        assertEquals(45.0, gauge(AiMetricContract.STORY_SPLIT_PENDING_OLDEST_AGE))
        assertEquals(330.0, gauge(AiMetricContract.STORY_ARTICLES_UNREVIEWED_OLDEST_AGE))
    }

    @Test
    @DisplayName("격리, 격리에 묶인 기사, 분리 응답, 확인하지 않은 제외의 수를 따로 낸다")
    fun exposeCounts() {
        metrics.record(
            AiTestFixture.storyBacklog(
                quarantinedCount = 2,
                quarantinedPendingCount = 7,
                splitPendingCount = 3,
                unreviewedExclusionCount = 4
            )
        )

        assertEquals(2.0, gauge(AiMetricContract.STORY_QUARANTINE_COUNT))
        assertEquals(7.0, gauge(AiMetricContract.STORY_QUARANTINE_PENDING_ARTICLES))
        assertEquals(3.0, gauge(AiMetricContract.STORY_SPLIT_PENDING_COUNT))
        assertEquals(4.0, gauge(AiMetricContract.STORY_ARTICLES_UNREVIEWED_COUNT))
    }

    @Test
    @DisplayName("대상이 없다는 측정 뒤에는 시간이 흘러도 경과 시간과 수가 0이다")
    fun exposeZeroWithoutTargets() {
        metrics.record(
            AiTestFixture.storyBacklog(
                oldestPendingAt = NOW.minus(Duration.ofSeconds(90)),
                quarantinedCount = 1,
                oldestQuarantinedAt = NOW
            )
        )
        metrics.record(AiTestFixture.storyBacklog())
        clock.advance(Duration.ofMinutes(5))

        assertEquals(0.0, gauge(AiMetricContract.STORY_PENDING_OLDEST_AGE))
        assertEquals(0.0, gauge(AiMetricContract.STORY_QUARANTINE_OLDEST_AGE))
        assertEquals(0.0, gauge(AiMetricContract.STORY_QUARANTINE_COUNT))
    }

    @Test
    @DisplayName("기준 시각이 지금보다 뒤이면 경과 시간이 0이다")
    fun clampNegativeAge() {
        metrics.record(AiTestFixture.storyBacklog(oldestPendingAt = NOW.plusSeconds(10)))

        assertEquals(0.0, gauge(AiMetricContract.STORY_PENDING_OLDEST_AGE))
    }

    @Test
    @DisplayName("마지막 성공 시각은 측정한 시각이고 다음 성공까지 그대로다")
    fun exposeLastSuccessTimestamp() {
        metrics.record(AiTestFixture.storyBacklog(measuredAt = NOW))
        clock.advance(Duration.ofMinutes(5))

        assertEquals(NOW.epochSecond.toDouble(), gauge(AiMetricContract.STORY_BACKLOG_LAST_SUCCESS_TIMESTAMP))

        metrics.record(AiTestFixture.storyBacklog(measuredAt = NOW.plusSeconds(300)))

        assertEquals(
            NOW.plusSeconds(300).epochSecond.toDouble(),
            gauge(AiMetricContract.STORY_BACKLOG_LAST_SUCCESS_TIMESTAMP)
        )
    }

    @Test
    @DisplayName("Prometheus에는 label 없는 표본이 계약 이름으로 나간다")
    fun exposePrometheusNames() {
        val prometheusRegistry = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)
        StoryBacklogMetrics(prometheusRegistry, clock).record(AiTestFixture.storyBacklog())

        val samples = prometheusRegistry.scrape().lines().filter { it.isNotBlank() && !it.startsWith("#") }

        assertEquals(
            setOf(
                "kachi_ai_story_pending_oldest_age_seconds",
                "kachi_ai_story_quarantine_count",
                "kachi_ai_story_quarantine_oldest_age_seconds",
                "kachi_ai_story_quarantine_pending_articles",
                "kachi_ai_story_summary_due_lag_seconds",
                "kachi_ai_story_split_pending_count",
                "kachi_ai_story_split_pending_oldest_age_seconds",
                "kachi_ai_story_articles_excluded_unreviewed_count",
                "kachi_ai_story_articles_excluded_unreviewed_oldest_age_seconds",
                "kachi_ai_story_backlog_last_success_timestamp_seconds"
            ),
            samples.map { it.substringBefore(' ') }.toSet()
        )
    }

    private fun gauge(name: String): Double {
        return registry.get(name).gauge().value()
    }
}
