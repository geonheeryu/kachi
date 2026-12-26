package me.rgunny.kachi.ai.application.service.backlog

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.ai.application.port.inbound.backlog.MeasureStoryBacklogUseCase
import me.rgunny.kachi.ai.application.port.inbound.backlog.model.StoryBacklog
import me.rgunny.kachi.ai.application.port.outbound.quarantine.StoryQuarantinePersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryPersistencePort
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantineStatus
import org.springframework.stereotype.Service

/**
 * 격리된 story를 먼저 읽고 그 story를 뺀 나머지에서 요약 대기를 측정하는 유스케이스.
 */
@Service
class MeasureStoryBacklogService(
    private val aiStoryPersistencePort: AiStoryPersistencePort,
    private val storyQuarantinePersistencePort: StoryQuarantinePersistencePort,
    private val clock: Clock
) : MeasureStoryBacklogUseCase {

    override suspend fun measure(): StoryBacklog {
        val now = Instant.now(clock)
        val quarantined = storyQuarantinePersistencePort.findAll(StoryQuarantineStatus.QUARANTINED)
        val oldestPendingAt = aiStoryPersistencePort.findOldestPendingAt(
            excluded = quarantined.map { it.storyId }.toSet()
        )

        return StoryBacklog(
            measuredAt = now,
            oldestPendingAt = oldestPendingAt,
            quarantinedCount = quarantined.size,
            oldestQuarantinedAt = quarantined.mapNotNull { it.quarantinedAt }.minOrNull()
        )
    }
}
