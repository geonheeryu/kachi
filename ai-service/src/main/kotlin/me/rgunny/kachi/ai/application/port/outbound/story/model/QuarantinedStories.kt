package me.rgunny.kachi.ai.application.port.outbound.story.model

import java.time.Instant

/**
 * 지금 격리된 story의 집계.
 *
 * @property oldestQuarantinedAt 가장 이른 격리 시각(격리된 story가 없으면 null)
 * @property pendingArticleCount 격리에 묶여 요약되지 않는 기사 수
 */
data class QuarantinedStories(
    val count: Int,
    val oldestQuarantinedAt: Instant?,
    val pendingArticleCount: Int
) {
    companion object {
        /** 격리된 story가 없는 집계. */
        val NONE = QuarantinedStories(count = 0, oldestQuarantinedAt = null, pendingArticleCount = 0)
    }
}
