package me.rgunny.kachi.collector.application.service.outbox

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.collector.application.port.inbound.outbox.MeasureCollectorOutboxBacklogUseCase
import me.rgunny.kachi.collector.application.port.inbound.outbox.model.CollectorOutboxBacklog
import me.rgunny.kachi.collector.application.port.outbound.outbox.CollectorOutboxPersistencePort
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxStatus
import org.springframework.stereotype.Service

/**
 * 가장 오래된 미발행 행과 DEAD 행의 수로 outbox 발행 대기를 측정하는 유스케이스.
 */
@Service
class MeasureCollectorOutboxBacklogService(
    private val outboxPersistencePort: CollectorOutboxPersistencePort,
    private val clock: Clock
) : MeasureCollectorOutboxBacklogUseCase {

    override suspend fun measure(): CollectorOutboxBacklog {
        val now = Instant.now(clock)

        return CollectorOutboxBacklog(
            measuredAt = now,
            oldestPendingAt = outboxPersistencePort.findOldestCreatedAt(UNPUBLISHED_STATUSES),
            deadCount = outboxPersistencePort.countByStatus(CollectorOutboxStatus.DEAD)
        )
    }

    private companion object {
        // 다시 시도할 때를 기다리는 PENDING과 claim한 채 멈춘 PUBLISHING을 포함한 미발행 상태
        val UNPUBLISHED_STATUSES = setOf(CollectorOutboxStatus.PENDING, CollectorOutboxStatus.PUBLISHING)
    }
}
