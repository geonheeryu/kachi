package me.rgunny.kachi.ai.application.port.outbound.outbox.model

import java.util.UUID
import me.rgunny.kachi.ai.domain.llm.LlmAttempt
import me.rgunny.kachi.ai.domain.story.AiStoryArticle

/**
 * 이벤트가 싣는, 격리를 일으킨 기사.
 */
data class FailedStoryArticle(
    val newsId: UUID,
    val title: String,
    val source: String,
    val url: String,
    val attempts: List<FailedLlmAttempt>
) {
    companion object {
        fun from(article: AiStoryArticle, attempts: List<LlmAttempt>): FailedStoryArticle {
            return FailedStoryArticle(
                newsId = article.newsId,
                title = article.title,
                source = article.source,
                url = article.url,
                attempts = attempts.map(FailedLlmAttempt::from)
            )
        }
    }
}
