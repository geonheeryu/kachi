package me.rgunny.kachi.ai.application.service.quarantine

import me.rgunny.kachi.ai.application.exception.StoryQuarantineNotFoundException
import me.rgunny.kachi.ai.application.port.inbound.article.model.StoryArticleSnapshot
import me.rgunny.kachi.ai.application.port.inbound.quarantine.FindStoryQuarantineDetailUseCase
import me.rgunny.kachi.ai.application.port.inbound.quarantine.model.FindStoryQuarantineDetailQuery
import me.rgunny.kachi.ai.application.port.inbound.quarantine.model.StoryQuarantineDetail
import me.rgunny.kachi.ai.application.port.inbound.quarantine.model.StoryQuarantineSnapshot
import me.rgunny.kachi.ai.application.port.outbound.quarantine.StoryQuarantinePersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryArticlePersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryPersistencePort
import org.springframework.stereotype.Service

/**
 * 한 story의 가장 최근 격리를 원인 기사, 제외한 기사, 요약을 기다리는 기사와 함께 읽는 조회 유스케이스.
 */
@Service
class FindStoryQuarantineDetailService(
    private val storyQuarantinePersistencePort: StoryQuarantinePersistencePort,
    private val aiStoryPersistencePort: AiStoryPersistencePort,
    private val aiStoryArticlePersistencePort: AiStoryArticlePersistencePort
) : FindStoryQuarantineDetailUseCase {

    override suspend fun find(query: FindStoryQuarantineDetailQuery): StoryQuarantineDetail {
        val quarantine = storyQuarantinePersistencePort.findLatest(query.storyId)
            ?: throw StoryQuarantineNotFoundException(query.storyId)
        val story = checkNotNull(aiStoryPersistencePort.findByStoryId(query.storyId)) {
            "격리된 story의 상태가 없습니다: ${query.storyId.value}"
        }
        val related = aiStoryArticlePersistencePort
            .findByNewsIds(quarantine.excludedNewsIds + listOfNotNull(quarantine.articleNewsId))
            .associateBy { it.newsId }
            .mapValues { StoryArticleSnapshot.from(it.value) }
        val pending = aiStoryArticlePersistencePort.findActive(
            storyId = story.storyId,
            afterSeq = story.summarizedThroughSeq,
            throughSeq = story.lastSeq,
            limit = StoryQuarantineDetail.MAX_PENDING_ARTICLES
        )

        return StoryQuarantineDetail(
            quarantine = StoryQuarantineSnapshot.from(quarantine),
            attempts = quarantine.attempts,
            article = quarantine.articleNewsId?.let(related::get),
            excludedArticles = quarantine.excludedNewsIds.mapNotNull(related::get),
            pendingCount = story.pendingCount,
            pendingArticles = pending.map(StoryArticleSnapshot::from)
        )
    }
}
