package me.rgunny.kachi.notification.domain

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.ADMIN_ID
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.DISPATCH_TOPIC
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.MESSAGE
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.NOW
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.RECIPIENT_ID
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.REQUESTER
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.REQUEST_ID
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("NotificationOperation")
class NotificationOperationTest {

    @Test
    @DisplayName("재발송은 원래 알림을 대상으로, 바뀌지 않은 상태와 새 알림의 식별자를 적는다")
    fun recordResend() {
        val original = notification()
        val resent = original.resend(NOW, "customer request")

        val operation = NotificationOperation.resend(resent, ADMIN_ID)

        assertEquals(NotificationOperationType.RESEND, operation.type)
        assertEquals(original.id.id, operation.targetId)
        assertEquals(ADMIN_ID, operation.adminId)
        assertEquals("customer request", operation.reason)
        assertEquals("REQUESTED" to "REQUESTED", operation.fromStatus to operation.toStatus)
        assertEquals(resent.created.id, operation.createdNotificationId)
        assertEquals(NOW, operation.operatedAt)
    }

    @Test
    @DisplayName("outbox 복구는 outbox를 대상으로 DEAD에서 PENDING으로 바뀐 것을 적는다")
    fun recordOutboxRecovery() {
        val dead = deadOutbox()

        val operation = NotificationOperation.recoverOutbox(dead, dead.recoverToPending(NOW), ADMIN_ID, "broker recovered", NOW)

        assertEquals(NotificationOperationType.OUTBOX_RECOVERY, operation.type)
        assertEquals(dead.id.id, operation.targetId)
        assertEquals("DEAD" to "PENDING", operation.fromStatus to operation.toStatus)
        assertNull(operation.createdNotificationId)
        assertEquals(NOW, operation.operatedAt)
    }

    @Test
    @DisplayName("DLT 폐기는 메시지에 남긴 사유와 시각을 적는다")
    fun recordDltDiscard() {
        val pending = dltMessage()

        val operation = NotificationOperation.discardDltMessage(pending, pending.discard(NOW, "stale message"), ADMIN_ID)

        assertEquals(NotificationOperationType.DLT_DISCARD, operation.type)
        assertEquals(pending.id.id, operation.targetId)
        assertEquals("stale message", operation.reason)
        assertEquals("PENDING" to "DISCARDED", operation.fromStatus to operation.toStatus)
        assertEquals(NOW, operation.operatedAt)
    }

    @Test
    @DisplayName("사유가 빈 기록은 만들지 않는다")
    fun rejectBlankReason() {
        val dead = deadOutbox()

        assertFailsWith<IllegalArgumentException> {
            NotificationOperation.recoverOutbox(dead, dead.recoverToPending(NOW), ADMIN_ID, " ", NOW)
        }
    }

    @Test
    @DisplayName("조작 전과 후의 대상이 다르면 기록을 만들지 않는다")
    fun rejectDifferentTargets() {
        assertFailsWith<IllegalArgumentException> {
            NotificationOperation.recoverOutbox(deadOutbox(), deadOutbox().recoverToPending(NOW), ADMIN_ID, "recover", NOW)
        }
    }

    private fun notification(): Notification {
        return Notification.request(
            requestId = REQUEST_ID,
            requester = REQUESTER,
            channel = NotificationChannel.SLACK,
            recipientId = RECIPIENT_ID,
            message = MESSAGE,
            origin = NotificationOrigin.NONE,
            now = NOW.minusSeconds(60),
        )
    }

    private fun deadOutbox(): NotificationOutbox {
        return NotificationOutbox.create(
            notificationId = NotificationId.newId(),
            topic = DISPATCH_TOPIC,
            partitionKey = RECIPIENT_ID,
            eventPayload = "{}",
            now = NOW.minusSeconds(60),
        )
            .markPublishing(NOW.minusSeconds(50), "publisher-1")
            .markDead("broker unavailable")
    }

    private fun dltMessage(): NotificationDltMessage {
        return NotificationDltMessage.record(
            originalTopic = DISPATCH_TOPIC,
            originalPartition = 0,
            originalOffset = 100,
            originalTimestamp = null,
            dltTopic = "$DISPATCH_TOPIC.dlt",
            dltPartition = 0,
            dltOffset = 200,
            consumerGroup = "notification-worker",
            messageKey = "key-1",
            payload = "{}",
            exceptionFqcn = null,
            exceptionMessage = null,
            deadLetteredAt = NOW.minusSeconds(60),
            storedAt = NOW.minusSeconds(59),
        )
    }
}
