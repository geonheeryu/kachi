package me.rgunny.kachi.notification.application.service

import me.rgunny.kachi.notification.application.port.inbound.outbox.model.DeadNotificationOutboxQuery
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.RecoverNotificationOutboxCommand
import me.rgunny.kachi.notification.application.port.outbound.notification.model.StalledNotification
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.NotificationOperationType
import me.rgunny.kachi.notification.domain.NotificationOutbox
import me.rgunny.kachi.notification.domain.NotificationOutboxStatus
import me.rgunny.kachi.notification.domain.NotificationStatus
import me.rgunny.kachi.notification.exception.InvalidNotificationStateException
import me.rgunny.kachi.notification.exception.NotificationOutboxNotFoundException
import me.rgunny.kachi.notification.fake.FakeNotificationPersistencePort
import me.rgunny.kachi.notification.fake.FakeNotificationRepublishPersistencePort
import me.rgunny.kachi.notification.fake.FakeOutboxPersistencePort
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.ADMIN_ID
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.CLOCK
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.DISPATCH_TOPIC
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.MESSAGE
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.NOW
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.ORIGIN
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.RECIPIENT_ID
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.REQUESTER
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.REQUEST_ID
import me.rgunny.kachi.notification.domain.retry.RetryPolicy
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@DisplayName("NotificationOutboxAdminService")
class NotificationOutboxAdminServiceTest {

    @Test
    @DisplayName("DEAD outbox 목록을 조회한다")
    fun findDead() = runSuspend {
        val deadOutbox = deadOutbox()
        val service = service(FakeOutboxPersistencePort(dead = listOf(deadOutbox)))

        val result = service.findDead(DeadNotificationOutboxQuery(batchSize = 10))

        assertEquals(1, result.outboxes.size)
        assertEquals(deadOutbox.id, result.outboxes.first().outboxId)
        assertEquals(NotificationOutboxStatus.DEAD, result.outboxes.first().status)
    }

    @ParameterizedTest
    @EnumSource(NotificationStatus::class, names = ["REQUESTED", "RETRY_WAIT"])
    @DisplayName("아직 발송하지 못한 알림을 REQUESTED로 되돌리고 그 DEAD outbox를 PENDING으로 복구한다")
    fun recover(status: NotificationStatus) = runSuspend {
        val notification = notification(status)
        val deadOutbox = deadOutbox(notification.id)
        val republishPersistence = republishPersistence(notification, deadOutbox)
        val service = service(FakeOutboxPersistencePort(dead = listOf(deadOutbox)), notification, republishPersistence)

        val result = service.recover(RecoverNotificationOutboxCommand(deadOutbox.id))

        assertEquals(NOW, result.recoveredAt)
        assertEquals(NotificationOutboxStatus.PENDING, result.outbox.status)
        assertEquals(0, result.outbox.retryCount)
        assertEquals(NOW, result.outbox.nextRetryAt)
        assertEquals(null, result.outbox.lastError)
        assertEquals(deadOutbox.id, republishPersistence.outboxes.single().id)
        assertEquals(NotificationOutboxStatus.PENDING, republishPersistence.outboxes.single().outboxStatus)
        assertEquals(NotificationStatus.REQUESTED, republishPersistence.requested.single().status)
    }

    @ParameterizedTest
    @EnumSource(NotificationStatus::class, names = ["REQUESTED", "RETRY_WAIT"], mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("발송 중이거나 끝난 알림의 DEAD outbox는 복구하지 않는다")
    fun rejectWhenNotificationIsNotAwaitingDispatch(status: NotificationStatus) {
        val notification = notification(status)
        val deadOutbox = deadOutbox(notification.id)
        val republishPersistence = republishPersistence(notification, deadOutbox)
        val service = service(FakeOutboxPersistencePort(dead = listOf(deadOutbox)), notification, republishPersistence)

        val failure = assertFailsWith<InvalidNotificationStateException> {
            runSuspend { service.recover(RecoverNotificationOutboxCommand(deadOutbox.id)) }
        }

        assertEquals(status, failure.currentStatus)
        assertEquals(emptyList(), republishPersistence.outboxes)
    }

    @Test
    @DisplayName("조회한 뒤 알림이나 outbox가 바뀌었으면 실패한다")
    fun rejectConflict() {
        val notification = notification(NotificationStatus.REQUESTED)
        val deadOutbox = deadOutbox(notification.id)
        val republishPersistence = republishPersistence(notification, deadOutbox).also {
            it.conflicting += notification.id
        }
        val service = service(FakeOutboxPersistencePort(dead = listOf(deadOutbox)), notification, republishPersistence)

        assertFailsWith<InvalidNotificationStateException> {
            runSuspend { service.recover(RecoverNotificationOutboxCommand(deadOutbox.id)) }
        }
    }

    @Test
    @DisplayName("outbox를 복구하면 조작한 관리자와 사유를 기록으로 남긴다")
    fun recordOperation() = runSuspend {
        val notification = notification(NotificationStatus.REQUESTED)
        val deadOutbox = deadOutbox(notification.id)
        val republishPersistence = republishPersistence(notification, deadOutbox)
        val service = service(FakeOutboxPersistencePort(dead = listOf(deadOutbox)), notification, republishPersistence)

        service.recover(RecoverNotificationOutboxCommand(deadOutbox.id), ADMIN_ID, "broker restored")

        val operation = republishPersistence.operations.single()
        assertEquals(NotificationOperationType.OUTBOX_RECOVERY, operation.type)
        assertEquals(deadOutbox.id.id, operation.targetId)
        assertEquals(ADMIN_ID, operation.adminId)
        assertEquals("broker restored", operation.reason)
        assertEquals("DEAD", operation.fromStatus)
        assertEquals("PENDING", operation.toStatus)
        assertEquals(NOW, operation.operatedAt)
    }

    @Test
    @DisplayName("outbox 복구의 사유를 알림의 상태 이력에 남긴다")
    fun recordReasonInHistory() = runSuspend {
        val notification = notification(NotificationStatus.REQUESTED)
        val deadOutbox = deadOutbox(notification.id)
        val republishPersistence = republishPersistence(notification, deadOutbox)
        val service = service(FakeOutboxPersistencePort(dead = listOf(deadOutbox)), notification, republishPersistence)

        service.recover(RecoverNotificationOutboxCommand(deadOutbox.id), ADMIN_ID, "broker restored")

        val history = republishPersistence.requested.single().uncommittedHistories.single()
        assertEquals("broker restored", history.reason)
    }

    @Test
    @DisplayName("outbox 복구의 사유가 비었으면 아무것도 저장하지 않는다")
    fun rejectBlankReason() {
        val notification = notification(NotificationStatus.REQUESTED)
        val deadOutbox = deadOutbox(notification.id)
        val republishPersistence = republishPersistence(notification, deadOutbox)
        val service = service(FakeOutboxPersistencePort(dead = listOf(deadOutbox)), notification, republishPersistence)

        assertFailsWith<IllegalArgumentException> {
            runSuspend { service.recover(RecoverNotificationOutboxCommand(deadOutbox.id), ADMIN_ID, " ") }
        }

        assertEquals(emptyList(), republishPersistence.requested)
        assertEquals(emptyList(), republishPersistence.operations)
    }

    @Test
    @DisplayName("저장하지 못한 outbox 복구는 기록을 남기지 않고 거부한다")
    fun rejectRecordedRecoveryOnConflict() {
        val notification = notification(NotificationStatus.REQUESTED)
        val deadOutbox = deadOutbox(notification.id)
        val republishPersistence = republishPersistence(notification, deadOutbox).also {
            it.conflicting += notification.id
        }
        val service = service(FakeOutboxPersistencePort(dead = listOf(deadOutbox)), notification, republishPersistence)

        assertFailsWith<InvalidNotificationStateException> {
            runSuspend { service.recover(RecoverNotificationOutboxCommand(deadOutbox.id), ADMIN_ID, "broker restored") }
        }

        assertEquals(emptyList(), republishPersistence.operations)
    }

    @Test
    @DisplayName("존재하지 않는 outbox 복구 요청은 실패한다")
    fun recoverNotFound() = runSuspend {
        val service = service(FakeOutboxPersistencePort())

        assertFailsWith<NotificationOutboxNotFoundException> {
            service.recover(RecoverNotificationOutboxCommand(deadOutbox().id))
        }
        Unit
    }

    private fun service(
        outboxPersistence: FakeOutboxPersistencePort,
        notification: Notification? = null,
        republishPersistence: FakeNotificationRepublishPersistencePort =
            FakeNotificationRepublishPersistencePort(emptyList()),
    ): NotificationOutboxAdminService {
        return NotificationOutboxAdminService(
            outboxPersistencePort = outboxPersistence,
            notificationPersistencePort = FakeNotificationPersistencePort().also { port ->
                notification?.let(port::put)
            },
            republishPersistencePort = republishPersistence,
            clock = CLOCK,
        )
    }

    private fun republishPersistence(
        notification: Notification,
        outbox: NotificationOutbox,
    ): FakeNotificationRepublishPersistencePort {
        return FakeNotificationRepublishPersistencePort(
            listOf(StalledNotification(notification, republishCount = 0, unpublishedOutbox = outbox, lastPublishedAt = null)),
        )
    }

    private fun notification(status: NotificationStatus): Notification {
        val processing = status == NotificationStatus.PROCESSING
        return Notification.restore(
            id = NotificationId.newId(),
            requestId = REQUEST_ID,
            requester = REQUESTER,
            channel = NotificationChannel.SLACK,
            recipientId = RECIPIENT_ID,
            message = MESSAGE,
            origin = ORIGIN,
            requestedAt = NOW.minusSeconds(60),
            status = status,
            failureReason = null,
            updatedAt = NOW.minusSeconds(30),
            lastTransitionAt = NOW.minusSeconds(30),
            dispatchAttempts = 0,
            resendCount = 0,
            resend = null,
            claimedAt = if (processing) NOW.minusSeconds(30) else null,
            claimedBy = if (processing) "worker-1" else null,
        )
    }

    private fun deadOutbox(notificationId: NotificationId = NotificationId.newId()): NotificationOutbox {
        return NotificationOutbox.create(
            notificationId = notificationId,
            topic = DISPATCH_TOPIC,
            partitionKey = RECIPIENT_ID,
            eventPayload = "{}",
            now = NOW.minusSeconds(60),
        ).markPublishing(NOW.minusSeconds(30), "publisher-1")
            .recordFailure(
                reason = "broker-down",
                retryPolicy = RetryPolicy(
                    maxAttempts = 1,
                    baseDelay = Duration.ofSeconds(1),
                    maxDelay = Duration.ofSeconds(1),
                ),
                now = NOW.minusSeconds(30),
            )
    }
}
