package me.rgunny.kachi.ai.fake

import java.util.UUID
import me.rgunny.kachi.ai.application.exception.AiException
import me.rgunny.kachi.ai.application.port.inbound.article.AcknowledgeArticleExclusionUseCase
import me.rgunny.kachi.ai.application.port.inbound.article.ExcludeStoryArticleUseCase
import me.rgunny.kachi.ai.application.port.inbound.article.RestoreStoryArticleUseCase
import me.rgunny.kachi.ai.application.port.inbound.article.model.AcknowledgeArticleExclusionCommand
import me.rgunny.kachi.ai.application.port.inbound.article.model.ExcludeStoryArticleCommand
import me.rgunny.kachi.ai.application.port.inbound.article.model.RestoreStoryArticleCommand
import me.rgunny.kachi.ai.application.port.inbound.article.model.StoryArticleSnapshot

/**
 * 기사 운영 유스케이스 셋의 호출을 동작 이름과 기사로 보관하는 fake.
 *
 * [failure]가 있으면 던지고, 없으면 [article]을 돌려준다.
 */
class RecordingStoryArticleOperations(
    private val article: StoryArticleSnapshot
) : RestoreStoryArticleUseCase,
    ExcludeStoryArticleUseCase,
    AcknowledgeArticleExclusionUseCase {
    val calls = mutableListOf<Pair<String, UUID>>()
    var failure: AiException? = null

    override suspend fun restore(command: RestoreStoryArticleCommand): StoryArticleSnapshot {
        return record("restore", command.newsId)
    }

    override suspend fun exclude(command: ExcludeStoryArticleCommand): StoryArticleSnapshot {
        return record("exclude", command.newsId)
    }

    override suspend fun acknowledge(command: AcknowledgeArticleExclusionCommand): StoryArticleSnapshot {
        return record("acknowledge", command.newsId)
    }

    private fun record(operation: String, newsId: UUID): StoryArticleSnapshot {
        calls += operation to newsId
        failure?.let { throw it }

        return article
    }
}
