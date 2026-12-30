package me.rgunny.kachi.ai.application.port.inbound.article.model

import me.rgunny.kachi.ai.application.port.outbound.story.model.ExcludedArticleCursor

/**
 * 제외한 기사의 조회 조건.
 *
 * @property after 앞 페이지의 [FindExcludedArticlesResult.next](첫 페이지면 null)
 */
data class FindExcludedArticlesQuery(
    val acknowledged: Boolean,
    val after: ExcludedArticleCursor?,
    val size: Int
) {
    init {
        require(size in 1..MAX_SIZE) { "조회 개수는 1 이상 $MAX_SIZE 이하여야 합니다: $size" }
    }

    companion object {
        const val MAX_SIZE = 100
    }
}
