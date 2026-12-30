package me.rgunny.kachi.ai.adapter.inbound.messaging

import java.util.UUID
import me.rgunny.kachi.ai.application.port.inbound.story.model.ApplyStoryMergeCommand
import me.rgunny.kachi.ai.application.port.inbound.story.model.ApplyStorySplitCommand
import me.rgunny.kachi.ai.application.port.inbound.story.model.RecordStoryArticleCommand
import me.rgunny.kachi.ai.application.port.inbound.story.model.RejectStorySplitCommand
import me.rgunny.kachi.ai.domain.keyword.AiKeyword
import me.rgunny.kachi.ai.domain.story.SplitRejectionReason
import me.rgunny.kachi.ai.domain.story.StoryId
import me.rgunny.kachi.ai.domain.story.StorySnapshot
import me.rgunny.kachi.story.contract.StoryArticleAttachedEvent
import me.rgunny.kachi.story.contract.StoryArticleSource
import me.rgunny.kachi.story.contract.StoryMergedEvent
import me.rgunny.kachi.story.contract.StorySplitEvent
import me.rgunny.kachi.story.contract.StorySplitRejectedEvent
import me.rgunny.kachi.story.contract.StorySplitRejectionReason

/**
 * story 이벤트 계약을 application 명령으로 옮기는 Mapper.
 */
object StoryEventMapper {

    fun toRecordCommand(event: StoryArticleAttachedEvent): RecordStoryArticleCommand {
        require(event.schemaVersion == StoryArticleAttachedEvent.CURRENT_SCHEMA_VERSION) {
            "unsupported story article attached schemaVersion=${event.schemaVersion}"
        }

        return RecordStoryArticleCommand(
            storyId = StoryId.of(UUID.fromString(event.storyId)),
            newsId = UUID.fromString(event.newsId),
            source = sourceName(event.source),
            title = event.title,
            excerpt = event.excerpt,
            url = event.url,
            publishedAt = event.publishedAt,
            collectedAt = event.collectedAt,
            snapshot = snapshotOf(event.storyVersion, event.storyKeywords, event.storyArticleCount),
            attachedAt = event.attachedAt
        )
    }

    fun toMergeCommand(event: StoryMergedEvent): ApplyStoryMergeCommand {
        require(event.schemaVersion == StoryMergedEvent.CURRENT_SCHEMA_VERSION) {
            "unsupported story merged schemaVersion=${event.schemaVersion}"
        }

        return ApplyStoryMergeCommand(
            storyId = StoryId.of(UUID.fromString(event.storyId)),
            mergedStoryId = StoryId.of(UUID.fromString(event.mergedStoryId)),
            snapshot = snapshotOf(event.storyVersion, event.storyKeywords, event.storyArticleCount),
            mergedAt = event.mergedAt
        )
    }

    fun toSplitCommand(event: StorySplitEvent): ApplyStorySplitCommand {
        require(event.schemaVersion == StorySplitEvent.CURRENT_SCHEMA_VERSION) {
            "unsupported story split schemaVersion=${event.schemaVersion}"
        }

        return ApplyStorySplitCommand(
            storyId = StoryId.of(UUID.fromString(event.storyId)),
            newStoryId = StoryId.of(UUID.fromString(event.newStoryId)),
            newsIds = event.newsIds.map(UUID::fromString),
            snapshot = snapshotOf(event.storyVersion, event.storyKeywords, event.storyArticleCount),
            newSnapshot = snapshotOf(event.newStoryVersion, event.newStoryKeywords, event.newStoryArticleCount),
            splitAt = event.splitAt
        )
    }

    fun toRejectCommand(event: StorySplitRejectedEvent): RejectStorySplitCommand {
        require(event.schemaVersion == StorySplitRejectedEvent.CURRENT_SCHEMA_VERSION) {
            "unsupported story split rejected schemaVersion=${event.schemaVersion}"
        }

        return RejectStorySplitCommand(
            storyId = StoryId.of(UUID.fromString(event.storyId)),
            requestId = event.requestId,
            newsIds = event.newsIds.map(UUID::fromString),
            reason = reasonOf(event.reason)
        )
    }

    private fun reasonOf(reason: StorySplitRejectionReason): SplitRejectionReason {
        return when (reason) {
            StorySplitRejectionReason.TOO_SIMILAR -> SplitRejectionReason.TOO_SIMILAR
            StorySplitRejectionReason.ALL_ARTICLES -> SplitRejectionReason.ALL_ARTICLES
            StorySplitRejectionReason.AUTO_SPLIT_DISABLED -> SplitRejectionReason.AUTO_SPLIT_DISABLED
            StorySplitRejectionReason.STORY_CLOSED -> SplitRejectionReason.STORY_CLOSED
            StorySplitRejectionReason.STORY_MERGED -> SplitRejectionReason.STORY_MERGED
            StorySplitRejectionReason.NOT_IN_STORY -> SplitRejectionReason.NOT_IN_STORY
        }
    }

    private fun snapshotOf(version: Long, keywords: List<String>, articleCount: Int): StorySnapshot {
        return StorySnapshot(
            sourceVersion = version,
            keywords = keywords.map(AiKeyword::of),
            articleCount = articleCount
        )
    }

    private fun sourceName(source: StoryArticleSource): String {
        return when (source) {
            StoryArticleSource.GOOGLE -> "GOOGLE"
            StoryArticleSource.NAVER -> "NAVER"
            StoryArticleSource.FINNHUB -> "FINNHUB"
        }
    }
}
