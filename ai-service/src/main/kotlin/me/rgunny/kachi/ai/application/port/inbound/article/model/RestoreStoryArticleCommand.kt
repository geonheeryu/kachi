package me.rgunny.kachi.ai.application.port.inbound.article.model

import java.util.UUID

/**
 * 제외한 기사를 되돌리라는 명령.
 */
data class RestoreStoryArticleCommand(
    val newsId: UUID
)
