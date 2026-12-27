package me.rgunny.kachi.ai.application.service.outbox

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.ai.application.port.inbound.outbox.MeasureAiOutboxBacklogUseCase
import me.rgunny.kachi.ai.application.port.inbound.outbox.model.AiOutboxBacklog
import me.rgunny.kachi.ai.application.port.outbound.outbox.AiOutboxPersistencePort
import me.rgunny.kachi.ai.domain.outbox.AiOutboxStatus
import org.springframework.stereotype.Service

/**
 * 가장 오래된 미발행 행과 DEAD 행의 수로 outbox 발행 대기를 측정하는 유스케이스.
 */
@Service
class MeasureAiOutboxBacklogService(
    private val outboxPersistencePort: AiOutboxPersistencePort,
    private val clock: Clock
) : MeasureAiOutboxBacklogUseCase {

    override suspend fun measure(): AiOutboxBacklog {
        val now = Instant.now(clock)

        return AiOutboxBacklog(
            measuredAt = now,
            oldestPendingAt = outboxPersistencePort.findOldestCreatedAt(UNPUBLISHED_STATUSES),
            deadCount = outboxPersistencePort.countByStatus(AiOutboxStatus.DEAD)
        )
    }

    private companion object {
        // 다시 시도할 때를 기다리는 PENDING과 claim한 채 멈춘 PUBLISHING을 포함한 미발행 상태
        val UNPUBLISHED_STATUSES = setOf(AiOutboxStatus.PENDING, AiOutboxStatus.PUBLISHING)
    }
}
