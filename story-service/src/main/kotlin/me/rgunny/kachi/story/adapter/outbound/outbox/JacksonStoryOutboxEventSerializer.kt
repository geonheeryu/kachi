package me.rgunny.kachi.story.adapter.outbound.outbox

import me.rgunny.kachi.story.application.port.outbound.outbox.StoryOutboxEventSerializer
import me.rgunny.kachi.story.application.port.outbound.outbox.model.StoryArticleAttachedEvent
import me.rgunny.kachi.story.application.port.outbound.outbox.model.StoryMergedEvent
import me.rgunny.kachi.story.application.port.outbound.outbox.model.StoryOutboxEvent
import me.rgunny.kachi.story.application.port.outbound.outbox.model.StorySplitEvent
import me.rgunny.kachi.story.application.port.outbound.outbox.model.StorySplitRejectedEvent
import me.rgunny.kachi.story.contract.StoryArticleAttachedEvent as StoryArticleAttachedContract
import me.rgunny.kachi.story.contract.StoryArticleSource
import me.rgunny.kachi.story.contract.StoryMergedEvent as StoryMergedContract
import me.rgunny.kachi.story.contract.StorySplitEvent as StorySplitContract
import me.rgunny.kachi.story.contract.StorySplitRejectedEvent as StorySplitRejectedContract
import me.rgunny.kachi.story.contract.StorySplitRejectionReason
import me.rgunny.kachi.story.domain.ArticleSource
import me.rgunny.kachi.story.domain.SplitRejectionReason
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

/**
 * application 이벤트를 계약 객체로 옮긴 뒤 JSON으로 쓰는 serializer.
 */
@Component
class JacksonStoryOutboxEventSerializer(
    private val jsonMapper: JsonMapper
) : StoryOutboxEventSerializer {

    override fun serialize(event: StoryOutboxEvent): String {
        val contract: Any = when (event) {
            is StoryArticleAttachedEvent -> toContract(event)
            is StoryMergedEvent -> toContract(event)
            is StorySplitEvent -> toContract(event)
            is StorySplitRejectedEvent -> toContract(event)
        }

        return jsonMapper.writeValueAsString(contract)
    }

    private fun toContract(event: StoryArticleAttachedEvent): StoryArticleAttachedContract {
        return StoryArticleAttachedContract(
            schemaVersion = event.schemaVersion,
            storyId = event.storyId.toString(),
            newsId = event.newsId.toString(),
            title = event.title,
            excerpt = event.excerpt,
            url = event.url,
            source = toContract(event.source),
            publishedAt = event.publishedAt,
            collectedAt = event.collectedAt,
            storyVersion = event.storyVersion,
            storyKeywords = event.storyKeywords,
            storyArticleCount = event.storyArticleCount,
            attachedAt = event.attachedAt
        )
    }

    private fun toContract(event: StoryMergedEvent): StoryMergedContract {
        return StoryMergedContract(
            schemaVersion = event.schemaVersion,
            storyId = event.storyId.toString(),
            mergedStoryId = event.mergedStoryId.toString(),
            storyVersion = event.storyVersion,
            storyKeywords = event.storyKeywords,
            storyArticleCount = event.storyArticleCount,
            mergedAt = event.mergedAt
        )
    }

    private fun toContract(event: StorySplitEvent): StorySplitContract {
        return StorySplitContract(
            schemaVersion = event.schemaVersion,
            storyId = event.storyId.toString(),
            newStoryId = event.newStoryId.toString(),
            newsIds = event.newsIds.map { it.toString() },
            storyVersion = event.storyVersion,
            storyKeywords = event.storyKeywords,
            storyArticleCount = event.storyArticleCount,
            newStoryVersion = event.newStoryVersion,
            newStoryKeywords = event.newStoryKeywords,
            newStoryArticleCount = event.newStoryArticleCount,
            splitAt = event.splitAt
        )
    }

    private fun toContract(event: StorySplitRejectedEvent): StorySplitRejectedContract {
        return StorySplitRejectedContract(
            schemaVersion = event.schemaVersion,
            requestId = event.requestId,
            storyId = event.storyId.toString(),
            newsIds = event.newsIds.map { it.toString() },
            reason = toContract(event.reason),
            rejectedAt = event.rejectedAt
        )
    }

    private fun toContract(source: ArticleSource): StoryArticleSource {
        return when (source) {
            ArticleSource.GOOGLE -> StoryArticleSource.GOOGLE
            ArticleSource.NAVER -> StoryArticleSource.NAVER
            ArticleSource.FINNHUB -> StoryArticleSource.FINNHUB
        }
    }

    private fun toContract(reason: SplitRejectionReason): StorySplitRejectionReason {
        return when (reason) {
            SplitRejectionReason.TOO_SIMILAR -> StorySplitRejectionReason.TOO_SIMILAR
            SplitRejectionReason.ALL_ARTICLES -> StorySplitRejectionReason.ALL_ARTICLES
            SplitRejectionReason.AUTO_SPLIT_DISABLED -> StorySplitRejectionReason.AUTO_SPLIT_DISABLED
            SplitRejectionReason.STORY_CLOSED -> StorySplitRejectionReason.STORY_CLOSED
            SplitRejectionReason.STORY_MERGED -> StorySplitRejectionReason.STORY_MERGED
            SplitRejectionReason.NOT_IN_STORY -> StorySplitRejectionReason.NOT_IN_STORY
        }
    }
}
