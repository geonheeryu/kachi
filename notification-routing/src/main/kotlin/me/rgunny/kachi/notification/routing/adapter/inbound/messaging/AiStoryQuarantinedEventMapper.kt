package me.rgunny.kachi.notification.routing.adapter.inbound.messaging

import me.rgunny.kachi.ai.contract.AiStoryQuarantineReason
import me.rgunny.kachi.ai.contract.AiStoryQuarantinedEvent
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.RouteQuarantineCommand
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.StoryQuarantineReason

/**
 * story 격리 계약을 routing command로 옮기는 Mapper.
 *
 * schemaVersion이 [AiStoryQuarantinedEvent.CURRENT_SCHEMA_VERSION]이 아니거나 command 규칙을 어기면 IllegalArgumentException을 던진다.
 */
object AiStoryQuarantinedEventMapper {

    fun toCommand(event: AiStoryQuarantinedEvent): RouteQuarantineCommand {
        require(event.schemaVersion == AiStoryQuarantinedEvent.CURRENT_SCHEMA_VERSION) {
            "unsupported ai story quarantined schemaVersion=${event.schemaVersion}"
        }

        return RouteQuarantineCommand(
            quarantineId = event.quarantineId,
            storyId = event.storyId,
            reason = toReason(event.reason),
            keywords = event.keywords,
            article = event.article?.let(AiStoryArticleMapper::toFailedArticle),
            pendingArticleCount = event.pendingArticleCount,
            oldestPendingAt = event.oldestPendingAt,
            excludedArticles = event.excludedArticles.map(AiStoryArticleMapper::toExcludedArticle),
            quarantinedAt = event.quarantinedAt,
        )
    }

    private fun toReason(reason: AiStoryQuarantineReason): StoryQuarantineReason {
        return when (reason) {
            AiStoryQuarantineReason.REPEATED_INPUT_FAILURE -> StoryQuarantineReason.REPEATED_INPUT_FAILURE
            AiStoryQuarantineReason.ROUND_INCONSISTENT -> StoryQuarantineReason.ROUND_INCONSISTENT
        }
    }
}
