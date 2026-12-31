package me.rgunny.kachi.ai.adapter.inbound.web.article.response

import java.time.Instant
import me.rgunny.kachi.ai.domain.story.ArticleExclusion

/**
 * 기사 제외 기록의 응답.
 */
data class ArticleExclusionResponse(
    val reason: String,
    val excludedAt: Instant,
    val acknowledgedAt: Instant?,
    val attempts: List<LlmAttemptResponse>
) {
    companion object {

        fun from(exclusion: ArticleExclusion): ArticleExclusionResponse {
            return ArticleExclusionResponse(
                reason = exclusion.reason.name,
                excludedAt = exclusion.excludedAt,
                acknowledgedAt = exclusion.acknowledgedAt,
                attempts = exclusion.attempts.map(LlmAttemptResponse::from)
            )
        }
    }
}
