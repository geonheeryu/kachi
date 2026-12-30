package me.rgunny.kachi.ai.application.port.outbound.outbox.model

import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.ai.domain.story.AiStoryArticle
import me.rgunny.kachi.ai.domain.story.ArticleExclusionReason

/**
 * 이벤트가 싣는, 요약에서 제외한 기사.
 */
data class ExcludedStoryArticle(
    val newsId: UUID,
    val title: String,
    val source: String,
    val url: String,
    val reason: ArticleExclusionReason,
    val excludedAt: Instant,
    val attempts: List<FailedLlmAttempt>
) {
    companion object {
        fun from(article: AiStoryArticle): ExcludedStoryArticle {
            val exclusion = requireNotNull(article.exclusion) { "제외되지 않은 기사입니다: ${article.newsId}" }

            return ExcludedStoryArticle(
                newsId = article.newsId,
                title = article.title,
                source = article.source,
                url = article.url,
                reason = exclusion.reason,
                excludedAt = exclusion.excludedAt,
                attempts = exclusion.attempts.map(FailedLlmAttempt::from)
            )
        }
    }
}
