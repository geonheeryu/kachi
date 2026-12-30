package me.rgunny.kachi.ai.adapter.inbound.web.quarantine.response

import me.rgunny.kachi.ai.adapter.inbound.web.article.response.LlmAttemptResponse
import me.rgunny.kachi.ai.adapter.inbound.web.article.response.StoryArticleResponse
import me.rgunny.kachi.ai.application.port.inbound.quarantine.model.StoryQuarantineDetail

/**
 * 한 story의 가장 최근 격리와 그 원인을 찾는 데 필요한 기사의 응답.
 */
data class StoryQuarantineDetailResponse(
    val quarantine: StoryQuarantineResponse,
    val attempts: List<LlmAttemptResponse>,
    val article: StoryArticleResponse?,
    val excludedArticles: List<StoryArticleResponse>,
    val pendingCount: Int,
    val pendingArticles: List<StoryArticleResponse>
) {
    companion object {

        fun from(detail: StoryQuarantineDetail): StoryQuarantineDetailResponse {
            return StoryQuarantineDetailResponse(
                quarantine = StoryQuarantineResponse.from(detail.quarantine),
                attempts = detail.attempts.map(LlmAttemptResponse::from),
                article = detail.article?.let(StoryArticleResponse::from),
                excludedArticles = detail.excludedArticles.map(StoryArticleResponse::from),
                pendingCount = detail.pendingCount,
                pendingArticles = detail.pendingArticles.map(StoryArticleResponse::from)
            )
        }
    }
}
