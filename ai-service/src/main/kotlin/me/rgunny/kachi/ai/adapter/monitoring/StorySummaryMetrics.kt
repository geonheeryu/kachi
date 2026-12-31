package me.rgunny.kachi.ai.adapter.monitoring

import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.DistributionSummary
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.Timer
import java.time.Duration
import me.rgunny.kachi.ai.application.port.inbound.summary.model.StorySummaryOutcome
import me.rgunny.kachi.ai.application.port.outbound.summary.StorySummaryMetricsPort
import me.rgunny.kachi.ai.application.port.outbound.summary.model.DraftDiscardReason
import me.rgunny.kachi.ai.domain.story.ArticleExclusionReason
import me.rgunny.kachi.ai.domain.summary.StoryDevelopmentKind
import org.springframework.stereotype.Component

/**
 * story 요약의 결과와 그 도중에 저장한 일을 [AiMetricContract]대로 기록하는 recorder.
 */
@Component
class StorySummaryMetrics(
    private val registry: MeterRegistry
) : StorySummaryMetricsPort {

    private val errorCounter: Counter = summaryCounter(AiMetricContract.SUMMARY_ERROR)
    private val delayTimer: Timer = registry.timer(AiMetricContract.STORY_SUMMARY_DELAY)
    private val stepArticles: DistributionSummary = registry.summary(AiMetricContract.STORY_SUMMARY_STEP_ARTICLES)
    private val restorationCounter: Counter = registry.counter(AiMetricContract.STORY_ARTICLES_RESTORED)

    init {
        StorySummaryOutcome.entries.forEach { summaryCounter(resultOf(it)) }
        StoryDevelopmentKind.entries.forEach { stepCounter(it) }
        VERSION_KINDS.forEach { kind -> VERSION_KINDS.forEach { judged -> versionCounter(kind, judged) } }
        DraftDiscardReason.entries.forEach { restartCounter(it) }
        ArticleExclusionReason.entries.forEach { exclusionCounter(it) }
    }

    /**
     * 맡은 story 하나를 내려놓은 까닭을 세는 함수.
     */
    fun recordOutcome(outcome: StorySummaryOutcome) {
        summaryCounter(resultOf(outcome)).increment()
    }

    /**
     * story를 맡거나 내려놓다가 예외로 끝난 실행을 세는 함수.
     */
    fun recordError() {
        errorCounter.increment()
    }

    override fun recordStep(kind: StoryDevelopmentKind, articleCount: Int) {
        stepCounter(kind).increment()
        stepArticles.record(articleCount.toDouble())
    }

    /**
     * [delay]의 두 시각은 다른 프로세스의 시계에서 오므로 차이가 음수일 수 있다.
     */
    override fun recordVersion(kind: StoryDevelopmentKind, judged: StoryDevelopmentKind, delay: Duration) {
        versionCounter(kind, judged).increment()
        delayTimer.record(delay.coerceAtLeast(Duration.ZERO))
    }

    override fun recordDiscardedDraft(reason: DraftDiscardReason) {
        restartCounter(reason).increment()
    }

    override fun recordExclusion(reason: ArticleExclusionReason) {
        exclusionCounter(reason).increment()
    }

    override fun recordRestoration() {
        restorationCounter.increment()
    }

    private fun resultOf(outcome: StorySummaryOutcome): String {
        return when (outcome) {
            StorySummaryOutcome.VERSION_CREATED -> AiMetricContract.SUMMARY_CREATED
            StorySummaryOutcome.CLOSED_WITHOUT_VERSION -> AiMetricContract.SUMMARY_CLOSED
            StorySummaryOutcome.QUARANTINED -> AiMetricContract.SUMMARY_QUARANTINED
            StorySummaryOutcome.POSTPONED -> AiMetricContract.SUMMARY_POSTPONED
            StorySummaryOutcome.YIELDED -> AiMetricContract.SUMMARY_YIELDED
            StorySummaryOutcome.CLAIM_EXPIRED -> AiMetricContract.SUMMARY_CLAIM_EXPIRED
            StorySummaryOutcome.CLAIM_LOST -> AiMetricContract.SUMMARY_CLAIM_LOST
        }
    }

    private fun summaryCounter(result: String): Counter {
        return registry.counter(AiMetricContract.STORY_SUMMARY, AiMetricContract.TAG_RESULT, result)
    }

    private fun stepCounter(kind: StoryDevelopmentKind): Counter {
        return registry.counter(AiMetricContract.STORY_SUMMARY_STEPS, AiMetricContract.TAG_KIND, kind.name)
    }

    private fun versionCounter(kind: StoryDevelopmentKind, judged: StoryDevelopmentKind): Counter {
        return registry.counter(
            AiMetricContract.STORY_SUMMARY_VERSIONS,
            AiMetricContract.TAG_KIND, kind.name,
            AiMetricContract.TAG_JUDGED, judged.name
        )
    }

    private fun restartCounter(reason: DraftDiscardReason): Counter {
        return registry.counter(AiMetricContract.STORY_SUMMARY_ROUND_RESTARTS, AiMetricContract.TAG_REASON, reason.name)
    }

    private fun exclusionCounter(reason: ArticleExclusionReason): Counter {
        return registry.counter(AiMetricContract.STORY_ARTICLES_EXCLUDED, AiMetricContract.TAG_REASON, reason.name)
    }

    private companion object {
        /** 버전이 가질 수 있는 종류(다른 사건으로 판정된 묶음은 버전에 실리지 않음). */
        val VERSION_KINDS = listOf(StoryDevelopmentKind.DEVELOPMENT, StoryDevelopmentKind.NO_CHANGE)
    }
}
