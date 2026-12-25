package me.rgunny.kachi.notification.service.fixture

import java.time.Instant
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.NotificationOutboxBacklog

/**
 * notification-service 테스트의 고정 값.
 */
object NotificationServiceTestFixture {

    val NOW: Instant = Instant.parse("2026-07-13T00:00:00Z")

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
