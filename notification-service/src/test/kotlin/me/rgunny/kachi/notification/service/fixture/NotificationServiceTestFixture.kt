package me.rgunny.kachi.notification.service.fixture

import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.notification.application.port.inbound.backlog.model.NotificationBacklog
import me.rgunny.kachi.notification.application.port.inbound.backlog.model.NotificationStatusBacklog
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.NotificationOutboxBacklog
import me.rgunny.kachi.notification.domain.NotificationDltMessageStatus
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.NotificationOutbox
import me.rgunny.kachi.notification.domain.NotificationOutboxId
import me.rgunny.kachi.notification.domain.NotificationOutboxStatus
import me.rgunny.kachi.notification.domain.NotificationStatus
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.dlt.NotificationDltMessageDocument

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

    fun dltMessageDocument(
        originalOffset: Long,
        deadLetteredAt: Instant,
        status: NotificationDltMessageStatus = NotificationDltMessageStatus.PENDING,
        discardedAt: Instant? = if (status == NotificationDltMessageStatus.DISCARDED) deadLetteredAt.plusSeconds(60) else null,
        discardReason: String? = discardedAt?.let { "operator discard" },
        reprocessedAt: Instant? = if (status == NotificationDltMessageStatus.REPROCESSED) deadLetteredAt.plusSeconds(60) else null,
        reprocessReason: String? = reprocessedAt?.let { "operator reprocess" },
    ): NotificationDltMessageDocument {
        return NotificationDltMessageDocument(
            id = UUID.nameUUIDFromBytes("notification.dispatch:0:$originalOffset".toByteArray()).toString(),
            originalTopic = "notification.dispatch",
            originalPartition = 0,
            originalOffset = originalOffset,
            originalTimestamp = deadLetteredAt.minusSeconds(1),
            dltTopic = "notification.dispatch.dlt",
            dltPartition = 0,
            dltOffset = originalOffset + 100,
            consumerGroup = "notification-worker",
            messageKey = "key-$originalOffset",
            payload = """{"notificationId":"n$originalOffset"}""",
            exceptionFqcn = "java.net.SocketTimeoutException",
            exceptionMessage = "timeout",
            deadLetteredAt = deadLetteredAt,
            storedAt = deadLetteredAt.plusSeconds(1),
            discardedAt = discardedAt,
            discardReason = discardReason,
            reprocessedAt = reprocessedAt,
            reprocessReason = reprocessReason,
            status = status.name,
        )
    }

    fun outbox(createdAt: Instant, status: NotificationOutboxStatus): NotificationOutbox {
        val publishing = status == NotificationOutboxStatus.PUBLISHING

        return NotificationOutbox.restore(
            id = NotificationOutboxId.newId(),
            notificationId = NotificationId.newId(),
            topic = "notification.dispatch",
            partitionKey = "user-1",
            eventPayload = """{"notificationId":"n1"}""",
            createdAt = createdAt,
            outboxStatus = status,
            retryCount = 0,
            nextRetryAt = createdAt,
            lastError = null,
            publishedAt = if (status == NotificationOutboxStatus.PUBLISHED) createdAt else null,
            claimedAt = if (publishing) createdAt else null,
            claimedBy = if (publishing) "publisher-1" else null,
        )
    }
}
