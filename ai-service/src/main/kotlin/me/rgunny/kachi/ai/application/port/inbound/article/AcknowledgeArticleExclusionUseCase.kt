package me.rgunny.kachi.ai.application.port.inbound.article

import me.rgunny.kachi.ai.application.port.inbound.article.model.AcknowledgeArticleExclusionCommand
import me.rgunny.kachi.ai.application.port.inbound.article.model.StoryArticleSnapshot

/**
 * 기사 제외를 되돌리지 않기로 확인하는 입력 포트.
 */
interface AcknowledgeArticleExclusionUseCase {
    suspend fun acknowledge(command: AcknowledgeArticleExclusionCommand): StoryArticleSnapshot
}
