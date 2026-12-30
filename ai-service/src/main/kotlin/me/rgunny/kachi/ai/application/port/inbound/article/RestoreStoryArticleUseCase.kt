package me.rgunny.kachi.ai.application.port.inbound.article

import me.rgunny.kachi.ai.application.port.inbound.article.model.RestoreStoryArticleCommand
import me.rgunny.kachi.ai.application.port.inbound.article.model.StoryArticleSnapshot

/**
 * 제외한 기사를 다시 요약할 기사로 되돌리는 입력 포트.
 */
interface RestoreStoryArticleUseCase {
    suspend fun restore(command: RestoreStoryArticleCommand): StoryArticleSnapshot
}
