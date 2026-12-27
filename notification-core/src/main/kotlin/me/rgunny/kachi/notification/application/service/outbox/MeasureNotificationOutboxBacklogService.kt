package me.rgunny.kachi.notification.application.service.outbox

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.notification.application.port.inbound.outbox.MeasureNotificationOutboxBacklogUseCase
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.NotificationOutboxBacklog
import me.rgunny.kachi.notification.application.port.outbound.outbox.NotificationOutboxPersistencePort
import me.rgunny.kachi.notification.domain.NotificationOutboxStatus
import me.rgunny.kachi.notification.domain.NotificationStatus

/** 가장 오래된 미발행 행과 복구를 기다리는 DEAD 행의 수로 outbox 발행 대기를 측정하는 application service. */
class MeasureNotificationOutboxBacklogService(
    private val outboxPersistencePort: NotificationOutboxPersistencePort,
    private val clock: Clock,
) : MeasureNotificationOutboxBacklogUseCase {

    override suspend fun measure(): NotificationOutboxBacklog {
        return NotificationOutboxBacklog(
            measuredAt = Instant.now(clock),
            oldestPendingAt = outboxPersistencePort.findOldestCreatedAt(UNPUBLISHED_STATUSES),
            deadCount = outboxPersistencePort.countDead(RECOVERABLE_NOTIFICATION_STATUSES),
        )
    }

    private companion object {
        // 재시도할 때를 기다리는 PENDING과 claim한 채 멈춘 PUBLISHING을 포함한 미발행 상태
        val UNPUBLISHED_STATUSES = setOf(NotificationOutboxStatus.PENDING, NotificationOutboxStatus.PUBLISHING)

        // 재발행이나 운영자 복구로 다시 발행할 수 있는 알림 상태(발송이 끝난 알림의 DEAD 행은 복구 대상이 아님)
        val RECOVERABLE_NOTIFICATION_STATUSES = setOf(
            NotificationStatus.REQUESTED,
            NotificationStatus.RETRY_WAIT,
            NotificationStatus.DEAD,
        )
    }
}
