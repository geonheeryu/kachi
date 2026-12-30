package me.rgunny.kachi.notification.routing.adapter.inbound.messaging

import me.rgunny.kachi.ai.contract.AiStoryArticlesExcludedEvent
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.RouteExclusionCommand

/**
 * 기사 제외 계약을 routing command로 옮기는 Mapper.
 *
 * schemaVersion이 [AiStoryArticlesExcludedEvent.CURRENT_SCHEMA_VERSION]이 아니거나 command 규칙을 어기면 IllegalArgumentException을 던진다.
 */
object AiStoryArticlesExcludedEventMapper {

    fun toCommand(event: AiStoryArticlesExcludedEvent): RouteExclusionCommand {
        require(event.schemaVersion == AiStoryArticlesExcludedEvent.CURRENT_SCHEMA_VERSION) {
            "unsupported ai story articles excluded schemaVersion=${event.schemaVersion}"
        }

        return RouteExclusionCommand(
            storyId = event.storyId,
            cutSeq = event.cutSeq,
            keywords = event.keywords,
            articles = event.articles.map(AiStoryArticleMapper::toExcludedArticle),
            pendingArticleCount = event.pendingArticleCount,
        )
    }
}
