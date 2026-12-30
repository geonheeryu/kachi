package me.rgunny.kachi.ai.application.service.backlog

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.ai.application.port.inbound.backlog.MeasureStoryBacklogUseCase
import me.rgunny.kachi.ai.application.port.inbound.backlog.model.StoryBacklog
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryArticlePersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryPersistencePort
import org.springframework.stereotype.Service

/**
 * 요약, 격리, 분리 응답, 제외 확인을 기다리는 것을 측정하는 유스케이스.
 */
@Service
class MeasureStoryBacklogService(
    private val aiStoryPersistencePort: AiStoryPersistencePort,
    private val aiStoryArticlePersistencePort: AiStoryArticlePersistencePort,
    private val clock: Clock
) : MeasureStoryBacklogUseCase {

    override suspend fun measure(): StoryBacklog {
        val now = Instant.now(clock)
        val quarantined = aiStoryPersistencePort.measureQuarantined()
        val splitPending = aiStoryArticlePersistencePort.measureSplitPending()
        val unreviewed = aiStoryArticlePersistencePort.measureUnreviewedExclusions()

        return StoryBacklog(
            measuredAt = now,
            oldestDueSince = aiStoryPersistencePort.findOldestDueSince(now),
            oldestPendingAt = aiStoryPersistencePort.findOldestPendingAt(),
            quarantinedCount = quarantined.count,
            oldestQuarantinedAt = quarantined.oldestQuarantinedAt,
            quarantinedPendingCount = quarantined.pendingArticleCount,
            splitPendingCount = splitPending.count,
            oldestSplitRequestedAt = splitPending.oldestSince,
            unreviewedExclusionCount = unreviewed.count,
            oldestUnreviewedExclusionAt = unreviewed.oldestSince
        )
    }
}
