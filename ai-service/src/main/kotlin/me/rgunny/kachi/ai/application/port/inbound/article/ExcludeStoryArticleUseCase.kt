package me.rgunny.kachi.ai.application.port.inbound.article

import me.rgunny.kachi.ai.application.port.inbound.article.model.ExcludeStoryArticleCommand
import me.rgunny.kachi.ai.application.port.inbound.article.model.StoryArticleSnapshot

/**
 * 요약을 기다리는 기사를 관리자가 직접 빼는 입력 포트.
 */
interface ExcludeStoryArticleUseCase {
    suspend fun exclude(command: ExcludeStoryArticleCommand): StoryArticleSnapshot
}
