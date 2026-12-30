package me.rgunny.kachi.ai.application.port.inbound.article.model

import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.ai.domain.story.AiStoryArticle
import me.rgunny.kachi.ai.domain.story.AiStoryArticleStatus
import me.rgunny.kachi.ai.domain.story.ArticleExclusion
import me.rgunny.kachi.ai.domain.story.StoryId

/**
 * 운영 응답이 쓰는 story 기사의 스냅샷.
 */
data class StoryArticleSnapshot(
    val newsId: UUID,
    val storyId: StoryId,
    val seq: Long,
    val source: String,
    val title: String,
    val excerpt: String,
    val url: String,
    val publishedAt: Instant,
    val attachedAt: Instant,
    val status: AiStoryArticleStatus,
    val exclusion: ArticleExclusion?
) {
    companion object {

        fun from(article: AiStoryArticle): StoryArticleSnapshot {
            return StoryArticleSnapshot(
                newsId = article.newsId,
                storyId = article.storyId,
                seq = article.seq,
                source = article.source,
                title = article.title,
                excerpt = article.excerpt,
                url = article.url,
                publishedAt = article.publishedAt,
                attachedAt = article.attachedAt,
                status = article.status,
                exclusion = article.exclusion
            )
        }
    }
}
