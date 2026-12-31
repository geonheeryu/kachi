package me.rgunny.kachi.ai.domain.story

import java.time.Instant

/**
 * 한 story에서 요약을 기다리는 기사의 수와 가장 이른 붙은 시각(기사가 없으면 null).
 */
data class PendingArticles(
    val count: Int,
    val oldestAttachedAt: Instant?
) {
    init {
        require(count >= 0) { "미요약 기사 수는 0 이상이어야 합니다: $count" }
        require((count == 0) == (oldestAttachedAt == null)) {
            "미요약 기사 수와 기준 시각이 맞지 않습니다: count=$count, oldest=$oldestAttachedAt"
        }
    }

    companion object {
        val NONE = PendingArticles(count = 0, oldestAttachedAt = null)
    }
}
