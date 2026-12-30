package me.rgunny.kachi.notification.service.fake

import java.util.UUID
import me.rgunny.kachi.notification.application.port.inbound.outbox.NotificationOutboxAdminUseCase
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.DeadNotificationOutboxQuery
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.NotificationOutboxAdminResult
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.NotificationOutboxSummary
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.RecoverNotificationOutboxCommand
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.RecoverNotificationOutboxResult
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.NotificationOutboxId
import me.rgunny.kachi.notification.domain.NotificationOutboxStatus
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.NOW

/**
 * 받은 요청을 기록하고 정해 둔 outbox를 돌려주는 outbox 운영 유스케이스.
 */
class RecordingNotificationOutboxAdminUseCase : NotificationOutboxAdminUseCase {
    val outboxId: NotificationOutboxId = NotificationOutboxId.newId()
    val notificationId: NotificationId = NotificationId.newId()
    var lastQuery: DeadNotificationOutboxQuery? = null
        private set

    /** 받은 복구 요청과 조작한 관리자. */
    val recoveries = mutableListOf<Pair<UUID, RecoverNotificationOutboxCommand>>()

    override suspend fun findDead(query: DeadNotificationOutboxQuery): NotificationOutboxAdminResult {
        lastQuery = query
        return NotificationOutboxAdminResult(
            outboxes = listOf(summary(NotificationOutboxStatus.DEAD))
        )
    }

    override suspend fun recover(
        command: RecoverNotificationOutboxCommand,
        adminId: UUID,
    ): RecoverNotificationOutboxResult {
        recoveries += adminId to command
        return RecoverNotificationOutboxResult(
            outbox = summary(NotificationOutboxStatus.PENDING),
            recoveredAt = NOW,
        )
    }

    private fun summary(status: NotificationOutboxStatus): NotificationOutboxSummary {
        return NotificationOutboxSummary(
            outboxId = outboxId,
            notificationId = notificationId,
            topic = "notification.dispatch",
            partitionKey = "user-1",
            status = status,
            retryCount = 0,
            nextRetryAt = NOW,
            lastError = null,
            createdAt = NOW.minusSeconds(60),
            publishedAt = null,
        )
    }
}
