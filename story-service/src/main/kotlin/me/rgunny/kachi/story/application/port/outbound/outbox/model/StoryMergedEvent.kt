package me.rgunny.kachi.story.application.port.outbound.outbox.model

import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.story.domain.Story
import me.rgunny.kachi.story.domain.outbox.StoryOutboxEventType

/**
 * story 하나가 다른 story에 흡수된 사건.
 */
data class StoryMergedEvent(
    val storyId: UUID,
    val mergedStoryId: UUID,
    val storyVersion: Long,
    val storyKeywords: List<String>,
    val storyArticleCount: Int,
    val mergedAt: Instant,
    override val schemaVersion: Int = SCHEMA_VERSION
) : StoryOutboxEvent {

    override val type: StoryOutboxEventType
        get() = StoryOutboxEventType.MERGED

    override val eventKey: String
        get() = "$mergedStoryId>$storyId"

    override val partitionKey: String
        get() = storyId.toString()

    companion object {
        const val SCHEMA_VERSION = 2

        /**
         * [merged]는 흡수된 뒤의 상태이고 [survivor]는 흡수한 뒤의 상태다.
         */
        fun from(merged: Story, survivor: Story): StoryMergedEvent {
            val target = requireNotNull(merged.mergedInto) { "흡수되지 않은 story입니다: ${merged.id}" }
            val mergedAt = requireNotNull(merged.closedAt) { "닫히지 않은 story입니다: ${merged.id}" }
            require(target == survivor.id) { "흡수한 story가 아닙니다: mergedInto=$target, survivor=${survivor.id}" }

            return StoryMergedEvent(
                storyId = target.value,
                mergedStoryId = merged.id.value,
                storyVersion = survivor.version,
                storyKeywords = survivor.keywords.map { it.value }.sorted(),
                storyArticleCount = survivor.articleCount,
                mergedAt = mergedAt
            )
        }
    }
}
