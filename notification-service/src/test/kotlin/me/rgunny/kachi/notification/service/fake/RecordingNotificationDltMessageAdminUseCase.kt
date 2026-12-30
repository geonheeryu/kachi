package me.rgunny.kachi.notification.service.fake

import java.util.UUID
import me.rgunny.kachi.notification.application.port.inbound.dlt.NotificationDltMessageAdminUseCase
import me.rgunny.kachi.notification.application.port.inbound.dlt.model.DiscardNotificationDltMessageCommand
import me.rgunny.kachi.notification.application.port.inbound.dlt.model.DiscardNotificationDltMessageResult
import me.rgunny.kachi.notification.application.port.inbound.dlt.model.NotificationDltMessageAdminResult
import me.rgunny.kachi.notification.application.port.inbound.dlt.model.NotificationDltMessageDetail
import me.rgunny.kachi.notification.application.port.inbound.dlt.model.NotificationDltMessageQuery
import me.rgunny.kachi.notification.application.port.inbound.dlt.model.NotificationDltMessageSummary
import me.rgunny.kachi.notification.domain.NotificationDltMessageId
import me.rgunny.kachi.notification.domain.NotificationDltMessageStatus
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.NOW

/**
 * 받은 요청을 기록하고 정해 둔 DLT 메시지를 돌려주는 DLT 운영 유스케이스.
 */
class RecordingNotificationDltMessageAdminUseCase : NotificationDltMessageAdminUseCase {
    val messageId: NotificationDltMessageId = NotificationDltMessageId.fromOriginalRecord("notification.dispatch", 0, 100)
    var lastQuery: NotificationDltMessageQuery? = null
        private set
    var lastMessageId: NotificationDltMessageId? = null
        private set

    /** 받은 폐기 요청과 조작한 관리자. */
    val discards = mutableListOf<Pair<UUID, DiscardNotificationDltMessageCommand>>()

    override suspend fun find(query: NotificationDltMessageQuery): NotificationDltMessageAdminResult {
        lastQuery = query
        return NotificationDltMessageAdminResult(
            messages = listOf(
                NotificationDltMessageSummary(
                    messageId = messageId,
                    status = NotificationDltMessageStatus.PENDING,
                    originalTopic = "notification.dispatch",
                    originalPartition = 0,
                    originalOffset = 100,
                    originalTimestamp = NOW.minusSeconds(1),
                    dltTopic = "notification.dispatch.dlt",
                    dltPartition = 0,
                    dltOffset = 200,
                    consumerGroup = "notification-worker",
                    messageKey = "key-1",
                    exceptionFqcn = "java.net.SocketTimeoutException",
                    exceptionMessage = "timeout",
                    deadLetteredAt = NOW,
                    storedAt = NOW.plusSeconds(1),
                    discardedAt = null,
                    discardReason = null,
                    reprocessedAt = null,
                    reprocessReason = null,
                )
            )
        )
    }

    override suspend fun get(messageId: NotificationDltMessageId): NotificationDltMessageDetail {
        lastMessageId = messageId
        return NotificationDltMessageDetail(
            messageId = messageId,
            status = NotificationDltMessageStatus.PENDING,
            originalTopic = "notification.dispatch",
            originalPartition = 0,
            originalOffset = 100,
            originalTimestamp = NOW.minusSeconds(1),
            dltTopic = "notification.dispatch.dlt",
            dltPartition = 0,
            dltOffset = 200,
            consumerGroup = "notification-worker",
            messageKey = "key-1",
            payload = """{"notificationId":"n1"}""",
            exceptionFqcn = "java.net.SocketTimeoutException",
            exceptionMessage = "timeout",
            deadLetteredAt = NOW,
            storedAt = NOW.plusSeconds(1),
            discardedAt = null,
            discardReason = null,
            reprocessedAt = null,
            reprocessReason = null,
        )
    }

    override suspend fun discard(
        command: DiscardNotificationDltMessageCommand,
        adminId: UUID,
    ): DiscardNotificationDltMessageResult {
        discards += adminId to command
        return DiscardNotificationDltMessageResult(
            messageId = command.messageId,
            status = NotificationDltMessageStatus.DISCARDED,
            discardedAt = NOW,
            discardReason = command.reason,
        )
    }
}
