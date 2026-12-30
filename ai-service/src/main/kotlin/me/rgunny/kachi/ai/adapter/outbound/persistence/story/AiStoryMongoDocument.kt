package me.rgunny.kachi.ai.adapter.outbound.persistence.story

import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.ai.domain.keyword.AiKeyword
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.StoryId
import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.index.CompoundIndex
import org.springframework.data.mongodb.core.index.CompoundIndexes
import org.springframework.data.mongodb.core.mapping.Document

/**
 * story 상태 사본의 MongoDB Document.
 *
 * _id는 storyId이며 story 하나당 document 하나다.
 * pending index는 tick의 요약 대상 조회(미요약 있음 + 기준 시각 경과)에 쓰인다.
 * oldestPendingAt 단독 index는 요약을 가장 오래 기다린 story 하나의 조회에 쓰인다.
 */
@Document(collection = "stories")
@CompoundIndexes(
    CompoundIndex(
        name = "ix_stories_pending_latest_version_at",
        def = "{'pendingCount': 1, 'latestVersionAt': 1}"
    ),
    CompoundIndex(
        name = "ix_stories_pending_oldest_pending_at",
        def = "{'pendingCount': 1, 'oldestPendingAt': 1}"
    ),
    CompoundIndex(
        name = "ix_stories_oldest_pending_at",
        def = "{'oldestPendingAt': 1}"
    )
)
data class AiStoryMongoDocument(
    @Id
    val id: UUID,
    val keywords: List<String>,
    val articleCount: Int,
    val latestVersion: Long,
    val latestVersionAt: Instant?,
    val summarizedKeywords: List<String>,
    val pendingCount: Int,
    val oldestPendingAt: Instant?,
    val mergedInto: UUID?,
    val version: Long,
    val updatedAt: Instant
) {

    fun toDomain(): AiStory {
        return AiStory.restore(
            storyId = StoryId.of(id),
            keywords = keywords.map(AiKeyword::of),
            articleCount = articleCount,
            latestVersion = latestVersion,
            latestVersionAt = latestVersionAt,
            summarizedKeywords = summarizedKeywords.map(AiKeyword::of),
            pendingCount = pendingCount,
            oldestPendingAt = oldestPendingAt,
            mergedInto = mergedInto?.let(StoryId::of),
            version = version,
            updatedAt = updatedAt
        )
    }

    companion object {
        fun fromDomain(story: AiStory): AiStoryMongoDocument {
            return AiStoryMongoDocument(
                id = story.storyId.value,
                keywords = story.keywords.map { it.value },
                articleCount = story.articleCount,
                latestVersion = story.latestVersion,
                latestVersionAt = story.latestVersionAt,
                summarizedKeywords = story.summarizedKeywords.map { it.value },
                pendingCount = story.pendingCount,
                oldestPendingAt = story.oldestPendingAt,
                mergedInto = story.mergedInto?.value,
                version = story.version,
                updatedAt = story.updatedAt
            )
        }
    }
}
