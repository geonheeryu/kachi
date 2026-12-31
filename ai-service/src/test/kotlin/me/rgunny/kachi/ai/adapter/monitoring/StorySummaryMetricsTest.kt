package me.rgunny.kachi.ai.adapter.monitoring

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.ai.application.port.inbound.summary.model.StorySummaryOutcome
import me.rgunny.kachi.ai.application.port.outbound.summary.model.DraftDiscardReason
import me.rgunny.kachi.ai.domain.story.ArticleExclusionReason
import me.rgunny.kachi.ai.domain.summary.StoryDevelopmentKind
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@DisplayName("StorySummaryMetrics")
class StorySummaryMetricsTest {

    private val registry = SimpleMeterRegistry()
    private val metrics = StorySummaryMetrics(registry)

    private fun count(name: String, vararg tags: String): Double = registry.get(name).tags(*tags).counter().count()

    private fun tagValues(name: String, key: String): Set<String?> {
        return registry.get(name).counters().map { it.id.getTag(key) }.toSet()
    }

    @Test
    @DisplayName("기록하기 전에도 결과, 종류, 사유의 counter가 모두 0으로 있다")
    fun registerCountersAtZero() {
        assertEquals(
            setOf("created", "closed", "quarantined", "postponed", "yielded", "claim_expired", "claim_lost", "error"),
            tagValues(AiMetricContract.STORY_SUMMARY, AiMetricContract.TAG_RESULT)
        )
        assertEquals(
            StoryDevelopmentKind.entries.map { it.name }.toSet(),
            tagValues(AiMetricContract.STORY_SUMMARY_STEPS, AiMetricContract.TAG_KIND)
        )
        assertEquals(4, registry.get(AiMetricContract.STORY_SUMMARY_VERSIONS).counters().size)
        assertEquals(
            DraftDiscardReason.entries.map { it.name }.toSet(),
            tagValues(AiMetricContract.STORY_SUMMARY_ROUND_RESTARTS, AiMetricContract.TAG_REASON)
        )
        assertEquals(
            ArticleExclusionReason.entries.map { it.name }.toSet(),
            tagValues(AiMetricContract.STORY_ARTICLES_EXCLUDED, AiMetricContract.TAG_REASON)
        )
        assertTrue(registry.meters.flatMap { it.measure() }.all { it.value == 0.0 })
    }

    @ParameterizedTest
    @EnumSource(StorySummaryOutcome::class)
    @DisplayName("맡은 결과마다 counter 하나만 오른다")
    fun countOutcome(outcome: StorySummaryOutcome) {
        metrics.recordOutcome(outcome)

        assertEquals(listOf(1.0), registry.get(AiMetricContract.STORY_SUMMARY).counters().map { it.count() }.filter { it > 0 })
    }

    @Test
    @DisplayName("버전은 저장한 종류와 LLM이 판정한 종류로 나눠 세고, 대기 시간이 음수면 0으로 잰다")
    fun recordVersion() {
        metrics.recordVersion(StoryDevelopmentKind.DEVELOPMENT, StoryDevelopmentKind.NO_CHANGE, Duration.ofMinutes(10))
        metrics.recordVersion(StoryDevelopmentKind.DEVELOPMENT, StoryDevelopmentKind.NO_CHANGE, Duration.ofSeconds(-3))

        val counted = count(
            AiMetricContract.STORY_SUMMARY_VERSIONS,
            AiMetricContract.TAG_KIND, "DEVELOPMENT",
            AiMetricContract.TAG_JUDGED, "NO_CHANGE"
        )
        assertEquals(2.0, counted)
        val delay = registry.get(AiMetricContract.STORY_SUMMARY_DELAY).timer()
        assertEquals(2, delay.count())
        assertEquals(600.0, delay.totalTime(TimeUnit.SECONDS))
    }

    @Test
    @DisplayName("묶음은 종류와 기사 수를, 버린 초안과 제외는 사유를, 복구는 수를 센다")
    fun recordSavedWork() {
        metrics.recordStep(StoryDevelopmentKind.NEW_STORY, articleCount = 7)
        metrics.recordDiscardedDraft(DraftDiscardReason.ARTICLE_MOVED)
        metrics.recordExclusion(ArticleExclusionReason.MANUAL)
        metrics.recordRestoration()
        metrics.recordError()

        assertEquals(1.0, count(AiMetricContract.STORY_SUMMARY_STEPS, AiMetricContract.TAG_KIND, "NEW_STORY"))
        assertEquals(7.0, registry.get(AiMetricContract.STORY_SUMMARY_STEP_ARTICLES).summary().totalAmount())
        assertEquals(1.0, count(AiMetricContract.STORY_SUMMARY_ROUND_RESTARTS, AiMetricContract.TAG_REASON, "ARTICLE_MOVED"))
        assertEquals(1.0, count(AiMetricContract.STORY_ARTICLES_EXCLUDED, AiMetricContract.TAG_REASON, "MANUAL"))
        assertEquals(1.0, count(AiMetricContract.STORY_ARTICLES_RESTORED))
        assertEquals(1.0, count(AiMetricContract.STORY_SUMMARY, AiMetricContract.TAG_RESULT, "error"))
    }
}
