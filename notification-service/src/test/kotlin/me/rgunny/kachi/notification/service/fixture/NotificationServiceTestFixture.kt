package me.rgunny.kachi.notification.service.fixture

import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.notification.application.port.inbound.backlog.model.NotificationBacklog
import me.rgunny.kachi.notification.application.port.inbound.backlog.model.NotificationStatusBacklog
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.NotificationOutboxBacklog
import me.rgunny.kachi.notification.domain.NotificationStatus

/**
 * notification-service 테스트의 고정 값.
 */
object NotificationServiceTestFixture {

    val NOW: Instant = Instant.parse("2026-07-13T00:00:00Z")
    val ADMIN_ID: UUID = UUID.fromString("00000000-0000-0000-0000-000000000001")

    fun notificationBacklog(
        measuredAt: Instant = NOW,
        requested: NotificationStatusBacklog = NotificationStatusBacklog(count = 0, oldestSince = null),
        deadCount: Long = 0,
    ): NotificationBacklog {
        return NotificationBacklog(
            measuredAt = measuredAt,
            inProgress = mapOf(
                NotificationStatus.REQUESTED to requested,
                NotificationStatus.PROCESSING to NotificationStatusBacklog(count = 0, oldestSince = null),
                NotificationStatus.RETRY_WAIT to NotificationStatusBacklog(count = 0, oldestSince = null),
            ),
            deadCount = deadCount,
        )
    }

    fun outboxBacklog(
        measuredAt: Instant = NOW,
        oldestPendingAt: Instant? = null,
        deadCount: Long = 0,
    ): NotificationOutboxBacklog {
        return NotificationOutboxBacklog(
            measuredAt = measuredAt,
            oldestPendingAt = oldestPendingAt,
            deadCount = deadCount,
        )
    }
}
