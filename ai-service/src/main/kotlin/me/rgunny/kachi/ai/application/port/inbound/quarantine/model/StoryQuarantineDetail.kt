package me.rgunny.kachi.ai.application.port.inbound.quarantine.model

import me.rgunny.kachi.ai.application.port.inbound.article.model.StoryArticleSnapshot
import me.rgunny.kachi.ai.domain.llm.LlmAttempt

/**
 * 한 story의 가장 최근 격리와 그 원인을 찾는 데 필요한 기사.
 *
 * @property article 격리를 일으킨 기사(기사 한 건으로 좁혀지지 않은 격리면 null)
 * @property excludedArticles 격리 전에 제외한 기사
 * @property pendingCount 요약을 기다리는 기사의 수
 * @property pendingArticles 요약을 기다리는 기사 가운데 일련번호가 가장 앞선 [MAX_PENDING_ARTICLES]건
 */
data class StoryQuarantineDetail(
    val quarantine: StoryQuarantineSnapshot,
    val attempts: List<LlmAttempt>,
    val article: StoryArticleSnapshot?,
    val excludedArticles: List<StoryArticleSnapshot>,
    val pendingCount: Int,
    val pendingArticles: List<StoryArticleSnapshot>
) {
    companion object {
        const val MAX_PENDING_ARTICLES = 100
    }
}
