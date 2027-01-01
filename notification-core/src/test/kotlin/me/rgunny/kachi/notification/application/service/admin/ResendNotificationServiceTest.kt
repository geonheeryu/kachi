package me.rgunny.kachi.notification.application.service.admin

import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import me.rgunny.kachi.notification.application.port.inbound.admin.model.ResendNotificationCommand
import me.rgunny.kachi.notification.application.port.outbound.outbox.model.NotificationDispatchMessage
import me.rgunny.kachi.notification.application.service.RequestNotificationPolicy
import me.rgunny.kachi.notification.application.service.runSuspend
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.NotificationOperationType
import me.rgunny.kachi.notification.domain.NotificationStatus
import me.rgunny.kachi.notification.exception.NotificationNotFoundException
import me.rgunny.kachi.notification.exception.NotificationResendCountMismatchException
import me.rgunny.kachi.notification.fake.FakeEventSerializer
import me.rgunny.kachi.notification.fake.FakeNotificationPersistencePort
import me.rgunny.kachi.notification.fake.FakeNotificationResendPersistencePort
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.ADMIN_ID
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.CLOCK
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.DEDUPE_TTL
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.DISPATCH_TOPIC
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.MESSAGE
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.NOW
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.ORIGIN
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.RECIPIENT_ID
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.REQUESTER
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.REQUEST_ID
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("ResendNotificationService")
class ResendNotificationServiceTest {

    private val notifications = FakeNotificationPersistencePort()
    private val resendPersistence = FakeNotificationResendPersistencePort(notifications)
    private val serializer = FakeEventSerializer()
    private val service = ResendNotificationService(
        notificationPersistencePort = notifications,
        resendPersistencePort = resendPersistence,
        eventSerializer = serializer,
        policy = RequestNotificationPolicy(dedupeTtl = DEDUPE_TTL, dispatchTopic = DISPATCH_TOPIC),
        clock = CLOCK,
    )

    @Test
    @DisplayName("이미 보낸 알림도 새 알림과 outbox로 접수하고 원래 알림의 상태는 그대로 둔다")
    fun resendSent() = runSuspend {
        val original = sentNotification().also(notifications::put)

        val result = service.resend(command(original.id), ADMIN_ID)

        val created = assertNotNull(notifications.findById(result.notificationId))
        assertEquals(NotificationStatus.REQUESTED, created.status)
        assertEquals(original.id, created.resend?.originalId)
        assertEquals("customer request", created.resend?.reason)
        assertEquals(NotificationStatus.SENT, notifications.findById(original.id)?.status)
        assertEquals(1, notifications.findById(original.id)?.resendCount)
        assertEquals(1, result.resendCount)
        assertEquals(original.id, result.originalId)
        assertEquals(NOW, result.requestedAt)
    }

    @Test
    @DisplayName("outbox에 새 알림의 발송 메시지를 싣는다")
    fun createOutboxForNewNotification() = runSuspend {
        val original = sentNotification().also(notifications::put)

        val result = service.resend(command(original.id), ADMIN_ID)

        val created = assertNotNull(notifications.findById(result.notificationId))
        assertEquals(listOf(NotificationDispatchMessage.from(created)), serializer.messages)
        val outbox = resendPersistence.outboxes.single()
        assertEquals(created.id, outbox.notificationId)
        assertEquals(DISPATCH_TOPIC, outbox.topic)
        assertEquals(RECIPIENT_ID, outbox.partitionKey)
        assertEquals("payload-${created.requestId}", outbox.eventPayload)
    }

    @Test
    @DisplayName("발행을 미루지 않으면 접수한 시각에 바로 발행한다")
    fun publishImmediately() = runSuspend {
        val original = sentNotification().also(notifications::put)

        service.resend(command(original.id), ADMIN_ID)

        assertEquals(NOW, resendPersistence.outboxes.single().nextRetryAt)
    }

    @Test
    @DisplayName("발행을 미루면 그만큼 뒤에 처음 발행한다")
    fun publishAfterDelay() = runSuspend {
        val original = sentNotification().also(notifications::put)

        service.resend(command(original.id).copy(publishDelay = Duration.ofSeconds(4)), ADMIN_ID)

        val outbox = resendPersistence.outboxes.single()
        assertEquals(NOW.plusSeconds(4), outbox.nextRetryAt)
        assertEquals(NOW, outbox.createdAt)
    }

    @Test
    @DisplayName("저장된 횟수가 운영자가 본 횟수와 다르면 저장된 횟수를 알리고 거부한다")
    fun rejectSeenCountMismatch() = runSuspend {
        val original = sentNotification().also(notifications::put)
        service.resend(command(original.id), ADMIN_ID)

        val failure = assertFailsWith<NotificationResendCountMismatchException> {
            service.resend(command(original.id), ADMIN_ID)
        }

        assertEquals(1, failure.currentResendCount)
        assertEquals(1, resendPersistence.outboxes.size)
    }

    @Test
    @DisplayName("저장하지 못한 재발송은 기록을 남기지 않고 거부한다. 새로 저장된 횟수를 알린다")
    fun rejectWhenOtherResendWins() = runSuspend {
        val original = sentNotification().also(notifications::put)
        resendPersistence.beforeSave = { notifications.put(original.resend(NOW, "other operator").original) }

        val failure = assertFailsWith<NotificationResendCountMismatchException> {
            service.resend(command(original.id), ADMIN_ID)
        }

        assertEquals(1, failure.currentResendCount)
        assertEquals(emptyList(), resendPersistence.outboxes)
        assertEquals(emptyList(), resendPersistence.operations)
    }

    @Test
    @DisplayName("다시 보낸 횟수를 보고 한 번 더 보낼 수 있다")
    fun resendAgain() = runSuspend {
        val original = sentNotification().also(notifications::put)
        service.resend(command(original.id), ADMIN_ID)

        val result = service.resend(command(original.id, seenResendCount = 1), ADMIN_ID)

        assertEquals(2, result.resendCount)
        assertEquals(2, resendPersistence.outboxes.size)
    }

    @Test
    @DisplayName("원래 알림이 없으면 거부한다")
    fun rejectUnknownNotification() = runSuspend {
        val missing = NotificationId.newId()

        val failure = assertFailsWith<NotificationNotFoundException> { service.resend(command(missing), ADMIN_ID) }

        assertEquals(missing, failure.notificationId)
    }

    @Test
    @DisplayName("재발송하면 조작한 관리자와 사유를 기록으로 남긴다")
    fun recordOperation() = runSuspend {
        val original = sentNotification().also(notifications::put)

        val result = service.resend(command(original.id), ADMIN_ID)

        val operation = resendPersistence.operations.single()
        assertEquals(NotificationOperationType.RESEND, operation.type)
        assertEquals(original.id.id, operation.targetId)
        assertEquals(ADMIN_ID, operation.adminId)
        assertEquals("customer request", operation.reason)
        assertEquals(result.notificationId, operation.createdNotificationId)
        assertEquals(NOW, operation.operatedAt)
        assertEquals(1, resendPersistence.outboxes.size)
    }

    @Test
    @DisplayName("재발송의 사유가 비었으면 아무것도 저장하지 않는다")
    fun rejectBlankReason() = runSuspend {
        val original = sentNotification().also(notifications::put)

        assertFailsWith<IllegalArgumentException> { service.resend(command(original.id, reason = " "), ADMIN_ID) }

        assertEquals(0, notifications.findById(original.id)?.resendCount)
        assertEquals(emptyList(), resendPersistence.outboxes)
        assertEquals(emptyList(), resendPersistence.operations)
    }

    private fun command(
        notificationId: NotificationId,
        seenResendCount: Int = 0,
        reason: String = "customer request",
    ): ResendNotificationCommand {
        return ResendNotificationCommand(notificationId, seenResendCount, reason)
    }

    private fun sentNotification(): Notification {
        return Notification.request(
            requestId = REQUEST_ID,
            requester = REQUESTER,
            channel = NotificationChannel.SLACK,
            recipientId = RECIPIENT_ID,
            message = MESSAGE,
            origin = ORIGIN,
            now = NOW.minusSeconds(60),
        )
            .markProcessing(NOW.minusSeconds(30), "worker-1")
            .markSent(NOW.minusSeconds(29))
    }
}
