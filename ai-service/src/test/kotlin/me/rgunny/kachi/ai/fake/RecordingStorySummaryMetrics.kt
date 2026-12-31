package me.rgunny.kachi.ai.fake

import java.time.Duration
import me.rgunny.kachi.ai.application.port.outbound.summary.StorySummaryMetricsPort
import me.rgunny.kachi.ai.application.port.outbound.summary.model.DraftDiscardReason
import me.rgunny.kachi.ai.domain.story.ArticleExclusionReason
import me.rgunny.kachi.ai.domain.summary.StoryDevelopmentKind

/**
 * 요약에서 저장한 일을 불린 순서대로 모으는 fake.
 */
class RecordingStorySummaryMetrics : StorySummaryMetricsPort {

    val steps = mutableListOf<Pair<StoryDevelopmentKind, Int>>()
    val versions = mutableListOf<Triple<StoryDevelopmentKind, StoryDevelopmentKind, Duration>>()
    val discardedDrafts = mutableListOf<DraftDiscardReason>()
    val exclusions = mutableListOf<ArticleExclusionReason>()
    var restorations = 0

    override fun recordStep(kind: StoryDevelopmentKind, articleCount: Int) {
        steps += kind to articleCount
    }

    override fun recordVersion(kind: StoryDevelopmentKind, judged: StoryDevelopmentKind, delay: Duration) {
        versions += Triple(kind, judged, delay)
    }

    override fun recordDiscardedDraft(reason: DraftDiscardReason) {
        discardedDrafts += reason
    }

    override fun recordExclusion(reason: ArticleExclusionReason) {
        exclusions += reason
    }

    override fun recordRestoration() {
        restorations++
    }
}
