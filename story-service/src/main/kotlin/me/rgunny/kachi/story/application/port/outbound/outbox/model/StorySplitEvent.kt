package me.rgunny.kachi.story.application.port.outbound.outbox.model

import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.story.domain.NewsId
import me.rgunny.kachi.story.domain.Story
import me.rgunny.kachi.story.domain.outbox.StoryOutboxEventType

/**
 * story 하나의 기사 일부가 새 story로 떼어진 사건.
 */
data class StorySplitEvent(
    val storyId: UUID,
    val newStoryId: UUID,
    val newsIds: List<UUID>,
    val storyVersion: Long,
    val storyKeywords: List<String>,
    val storyArticleCount: Int,
    val newStoryVersion: Long,
    val newStoryKeywords: List<String>,
    val newStoryArticleCount: Int,
    val splitAt: Instant,
    override val schemaVersion: Int = SCHEMA_VERSION
) : StoryOutboxEvent {

    override val type: StoryOutboxEventType
        get() = StoryOutboxEventType.SPLIT

    override val eventKey: String
        get() = "split:$storyId:$newStoryId"

    override val partitionKey: String
        get() = storyId.toString()

    companion object {
        const val SCHEMA_VERSION = 1

        /**
         * [original]과 [newStory]는 분리한 뒤의 상태이고 [movedNewsIds]는 새 story로 옮긴 기사다.
         */
        fun from(original: Story, newStory: Story, movedNewsIds: List<NewsId>, splitAt: Instant): StorySplitEvent {
            require(original.id != newStory.id) { "원 story와 새 story가 같습니다: ${original.id}" }
            require(movedNewsIds.isNotEmpty()) { "옮긴 기사가 없습니다: story=${original.id}" }

            return StorySplitEvent(
                storyId = original.id.value,
                newStoryId = newStory.id.value,
                newsIds = movedNewsIds.map { it.value },
                storyVersion = original.version,
                storyKeywords = original.keywords.map { it.value }.sorted(),
                storyArticleCount = original.articleCount,
                newStoryVersion = newStory.version,
                newStoryKeywords = newStory.keywords.map { it.value }.sorted(),
                newStoryArticleCount = newStory.articleCount,
                splitAt = splitAt
            )
        }
    }
}
