package me.rgunny.kachi.story.application.service.outbox

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.story.application.port.inbound.outbox.MeasureStoryOutboxBacklogUseCase
import me.rgunny.kachi.story.application.port.inbound.outbox.model.StoryOutboxBacklog
import me.rgunny.kachi.story.application.port.outbound.outbox.StoryOutboxPersistencePort
import me.rgunny.kachi.story.domain.outbox.StoryOutboxStatus
import org.springframework.stereotype.Service

/**
 * 가장 오래된 미발행 행과 DEAD 행의 수로 outbox 발행 대기를 측정하는 유스케이스.
 */
@Service
class MeasureStoryOutboxBacklogService(
    private val outboxPersistencePort: StoryOutboxPersistencePort,
    private val clock: Clock
) : MeasureStoryOutboxBacklogUseCase {

    override suspend fun measure(): StoryOutboxBacklog {
        val now = Instant.now(clock)

        return StoryOutboxBacklog(
            measuredAt = now,
            oldestPendingAt = outboxPersistencePort.findOldestCreatedAt(UNPUBLISHED_STATUSES),
            deadCount = outboxPersistencePort.countByStatus(StoryOutboxStatus.DEAD)
        )
    }

    private companion object {
        // 다시 시도할 때를 기다리는 PENDING과 claim한 채 멈춘 PUBLISHING을 포함한 미발행 상태
        val UNPUBLISHED_STATUSES = setOf(StoryOutboxStatus.PENDING, StoryOutboxStatus.PUBLISHING)
    }
}
