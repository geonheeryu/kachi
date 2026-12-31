package me.rgunny.kachi.ai.application.service.article

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.ai.application.exception.StoryRecordConflictException
import me.rgunny.kachi.ai.application.port.inbound.article.AcknowledgeArticleExclusionUseCase
import me.rgunny.kachi.ai.application.port.inbound.article.model.AcknowledgeArticleExclusionCommand
import me.rgunny.kachi.ai.application.port.inbound.article.model.StoryArticleSnapshot
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryPersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryArticleChange
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryArticleChanges
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * 관리자가 되돌리지 않기로 한 제외를 확인된 것으로 기록하는 유스케이스.
 */
@Service
class AcknowledgeArticleExclusionService(
    private val aiStoryPersistencePort: AiStoryPersistencePort,
    private val storyArticleFinder: StoryArticleFinder,
    private val clock: Clock
) : AcknowledgeArticleExclusionUseCase {

    override suspend fun acknowledge(command: AcknowledgeArticleExclusionCommand): StoryArticleSnapshot {
        var article = storyArticleFinder.findExcluded(command.newsId)
        repeat(MAX_CAS_ATTEMPTS) {
            val acknowledged = article.acknowledgeExclusion(Instant.now(clock))
            val saved = aiStoryPersistencePort.saveChanges(
                StoryArticleChanges(
                    stories = emptyList(),
                    articles = listOf(StoryArticleChange(before = article, after = acknowledged)),
                    outboxes = emptyList()
                )
            )
            if (saved) {
                log.info(
                    "Story article exclusion acknowledged: newsId={}, storyId={}",
                    acknowledged.newsId,
                    acknowledged.storyId.value
                )

                return StoryArticleSnapshot.from(acknowledged)
            }
            article = storyArticleFinder.findExcluded(command.newsId)
        }

        throw StoryRecordConflictException(storyId = article.storyId, attempts = MAX_CAS_ATTEMPTS)
    }

    private companion object {
        val log = LoggerFactory.getLogger(AcknowledgeArticleExclusionService::class.java)

        /** CAS 경합 재시도 상한. */
        const val MAX_CAS_ATTEMPTS = 3
    }
}
