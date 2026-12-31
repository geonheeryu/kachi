package me.rgunny.kachi.ai.contract

import java.time.Instant

/**
 * ai-service가 story 격리를 알릴 때 사용하는 이벤트 계약.
 *
 * [quarantineId]는 격리마다 새로 만든 값이고 재전달된 이벤트도 같은 값이다.
 */
data class AiStoryQuarantinedEvent(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val quarantineId: String,
    val storyId: String,
    val reason: AiStoryQuarantineReason,
    /** story에 붙은 canonicalKey 목록. */
    val keywords: List<String>,
    /** 격리를 일으킨 기사(기사 한 건으로 좁혀지지 않은 격리면 null). */
    val article: AiFailedStoryArticle?,
    val pendingArticleCount: Int,
    /** 가장 오래된 미요약 기사가 붙은 시각(미요약 기사가 없으면 null). */
    val oldestPendingAt: Instant?,
    /** 격리 전에 요약에서 제외했고 아직 알리지 않은 기사 목록. */
    val excludedArticles: List<AiExcludedStoryArticle>,
    val quarantinedAt: Instant
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 2
    }
}
