package me.rgunny.kachi.ai.adapter.outbound.persistence.story

import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.ai.domain.story.AiStoryArticle
import me.rgunny.kachi.ai.domain.story.StoryId
import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.index.CompoundIndex
import org.springframework.data.mongodb.core.index.CompoundIndexes
import org.springframework.data.mongodb.core.mapping.Document
import org.springframework.data.mongodb.core.query.Criteria

/**
 * 기사 사본의 MongoDB Document.
 *
 * _id는 newsId이며 기사 한 건은 story 하나에만 속한다.
 * pending index는 story의 미요약 기사 조회(attachedAt 오름차순)에, title index는 같은 제목의 조회에 쓰인다.
 */
@Document(collection = "story_articles")
@CompoundIndexes(
    CompoundIndex(
        name = "ix_story_articles_story_repeated_pending_attached_at",
        def = "{'storyId': 1, 'repeated': 1, 'summarizedInVersion': 1, 'attachedAt': 1}"
    ),
    CompoundIndex(
        name = "ix_story_articles_story_title_key",
        def = "{'storyId': 1, 'titleKey': 1}"
    )
)
data class AiStoryArticleMongoDocument(
    @Id
    val id: UUID,
    val storyId: UUID,
    val source: String,
    val title: String,
    val excerpt: String,
    val url: String,
    val publishedAt: Instant,
    val collectedAt: Instant,
    val attachedAt: Instant,
    val summarizedInVersion: Long?,
    val repeated: Boolean,
    val titleKey: String
) {

    fun toDomain(): AiStoryArticle {
        return AiStoryArticle.restore(
            newsId = id,
            storyId = StoryId.of(storyId),
            source = source,
            title = title,
            excerpt = excerpt,
            url = url,
            publishedAt = publishedAt,
            collectedAt = collectedAt,
            attachedAt = attachedAt,
            summarizedInVersion = summarizedInVersion,
            repeated = repeated
        )
    }

    companion object {
        fun fromDomain(article: AiStoryArticle): AiStoryArticleMongoDocument {
            return AiStoryArticleMongoDocument(
                id = article.newsId,
                storyId = article.storyId.value,
                source = article.source,
                title = article.title,
                excerpt = article.excerpt,
                url = article.url,
                publishedAt = article.publishedAt,
                collectedAt = article.collectedAt,
                attachedAt = article.attachedAt,
                summarizedInVersion = article.summarizedInVersion,
                repeated = article.repeated,
                titleKey = article.titleKey.value
            )
        }

        /**
         * story의 미요약 기사를 고르는 조건을 만드는 함수.
         */
        fun pendingOf(storyId: StoryId): Criteria {
            return Criteria.where("storyId").`is`(storyId.value)
                .and("repeated").`is`(false)
                .and("summarizedInVersion").isNull()
        }
    }
}
