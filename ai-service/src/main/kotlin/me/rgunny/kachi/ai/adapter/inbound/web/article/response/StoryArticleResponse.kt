package me.rgunny.kachi.ai.adapter.inbound.web.article.response

import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.ai.application.port.inbound.article.model.StoryArticleSnapshot

/**
 * story 기사 한 건의 응답.
 */
data class StoryArticleResponse(
    val newsId: UUID,
    val storyId: UUID,
    val seq: Long,
    val source: String,
    val title: String,
    val excerpt: String,
    val url: String,
    val publishedAt: Instant,
    val attachedAt: Instant,
    val status: String,
    val exclusion: ArticleExclusionResponse?
) {
    companion object {

        fun from(snapshot: StoryArticleSnapshot): StoryArticleResponse {
            return StoryArticleResponse(
                newsId = snapshot.newsId,
                storyId = snapshot.storyId.value,
                seq = snapshot.seq,
                source = snapshot.source,
                title = snapshot.title,
                excerpt = snapshot.excerpt,
                url = snapshot.url,
                publishedAt = snapshot.publishedAt,
                attachedAt = snapshot.attachedAt,
                status = snapshot.status.name,
                exclusion = snapshot.exclusion?.let(ArticleExclusionResponse::from)
            )
        }
    }
}
