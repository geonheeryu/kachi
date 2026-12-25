package me.rgunny.kachi.notification.application.service.outbox

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.notification.application.port.inbound.outbox.MeasureNotificationOutboxBacklogUseCase
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.NotificationOutboxBacklog
import me.rgunny.kachi.notification.application.port.outbound.outbox.NotificationOutboxPersistencePort
import me.rgunny.kachi.notification.domain.NotificationOutboxStatus

/** 가장 오래된 미발행 행과 DEAD 행의 수로 outbox 밀림을 측정하는 application service. */
class MeasureNotificationOutboxBacklogService(
    private val outboxPersistencePort: NotificationOutboxPersistencePort,
    private val clock: Clock,
) : MeasureNotificationOutboxBacklogUseCase {

    override suspend fun measure(): NotificationOutboxBacklog {
        return NotificationOutboxBacklog(
            measuredAt = Instant.now(clock),
            oldestPendingAt = outboxPersistencePort.findOldestCreatedAt(UNPUBLISHED_STATUSES),
            deadCount = outboxPersistencePort.countByStatus(NotificationOutboxStatus.DEAD),
        )
    }

    private companion object {
        // 재시도할 때를 기다리는 PENDING과 claim한 채 멈춘 PUBLISHING을 포함한 미발행 상태
        val UNPUBLISHED_STATUSES = setOf(NotificationOutboxStatus.PENDING, NotificationOutboxStatus.PUBLISHING)
    }
}
