package me.rgunny.kachi.ai.application.port.inbound.article.model

import java.util.UUID

/**
 * 기사 제외를 확인했다는 명령.
 */
data class AcknowledgeArticleExclusionCommand(
    val newsId: UUID
)
