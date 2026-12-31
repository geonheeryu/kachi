package me.rgunny.kachi.ai.application.port.inbound.article.model

import java.util.UUID

/**
 * 기사를 요약에서 빼라는 명령.
 */
data class ExcludeStoryArticleCommand(
    val newsId: UUID
)
