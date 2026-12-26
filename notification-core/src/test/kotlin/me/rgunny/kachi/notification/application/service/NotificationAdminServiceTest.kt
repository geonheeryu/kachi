package me.rgunny.kachi.notification.application.service

import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationHistoryQuery
import me.rgunny.kachi.notification.application.port.inbound.admin.model.RecoverDeadNotificationCommand
import me.rgunny.kachi.notification.application.port.inbound.admin.model.UnresolvedNotificationQuery
import me.rgunny.kachi.notification.application.port.outbound.notification.model.StalledNotification
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.domain.NotificationOutbox
import me.rgunny.kachi.notification.domain.NotificationOutboxStatus
import me.rgunny.kachi.notification.domain.NotificationStatus
import me.rgunny.kachi.notification.exception.InvalidNotificationStateException
import me.rgunny.kachi.notification.fake.FakeEventSerializer
import me.rgunny.kachi.notification.fake.FakeNotificationAdminPersistencePort
import me.rgunny.kachi.notification.fake.FakeNotificationPersistencePort
import me.rgunny.kachi.notification.fake.FakeNotificationRepublishPersistencePort
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.CLOCK
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.MESSAGE
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.NOW
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.REQUESTER
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import me.rgunny.kachi.notification.domain.NotificationOrigin

@DisplayName("NotificationAdminService")
class NotificationAdminServiceTest {

    @Test
    @DisplayName("DEAD와 OUTCOME_UNKNOWN 알림을 최신 변경순으로 조회한다")
    fun findUnresolved() = runSuspend {
        val dead = deadNotification()
        val unknown = requestedNotification("request-unknown")
            .markProcessing(NOW.plusSeconds(4), "worker-1")
            .markOutcomeUnknown(NOW.plusSeconds(5), "response timeout")
        val notificationPersistence = FakeNotificationPersistencePort().also {
            it.put(dead)
            it.put(unknown)
            it.put(requestedNotification("request-live"))
        }
        val service = service(notificationPersistence)

        val result = service.findUnresolved(UnresolvedNotificationQuery(batchSize = 10))

        assertEquals(listOf(unknown.id, dead.id), result.notifications.map { it.notificationId })
        assertEquals(listOf(NotificationStatus.OUTCOME_UNKNOWN, NotificationStatus.DEAD), result.notifications.map { it.status })
    }

    @Test
    @DisplayName("notification 상태 전이 history를 조회한다")
    fun findHistories() = runSuspend {
        val notification = deadNotification()
        val notificationPersistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val adminPersistence = FakeNotificationAdminPersistencePort(notificationPersistence).also {
            it.histories[notification.id] = notification.uncommittedHistories.toMutableList()
        }
        val service = service(notificationPersistence, adminPersistence = adminPersistence)

        val result = service.findHistories(NotificationHistoryQuery(notification.id, batchSize = 10))

        assertEquals(3, result.histories.size)
        assertEquals(NotificationStatus.REQUESTED, result.histories.first().fromStatus)
        assertEquals(NotificationStatus.DEAD, result.histories.last().toStatus)
    }

    @Test
    @DisplayName("끝나지 않은 outbox가 없는 DEAD notification은 REQUESTED로 되돌리고 새 outbox를 만든다")
    fun recoverDead() = runSuspend {
        val notification = deadNotification()
        val notificationPersistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val republishPersistence = republishPersistence(notification)
        val serializer = FakeEventSerializer()
        val service = service(notificationPersistence, republishPersistence, serializer = serializer)

        val result = service.recoverDead(
            RecoverDeadNotificationCommand(notification.id, "operator retry")
        )

        assertEquals(NotificationStatus.REQUESTED, result.status)
        val requested = republishPersistence.requested.single()
        assertEquals(NotificationStatus.REQUESTED, requested.status)
        assertEquals(null, requested.failureReason)
        assertEquals(0, requested.dispatchAttempts)
        val outbox = republishPersistence.outboxes.single()
        assertEquals(result.outboxId, outbox.id)
        assertEquals(notification.id, outbox.notificationId)
        assertEquals("notification.dispatch", outbox.topic)
        assertEquals("payload-${notification.requestId}", outbox.eventPayload)
        assertEquals(notification.id, serializer.messages.single().notificationId)
    }

    @Test
    @DisplayName("DEAD outbox가 남은 notification은 새 outbox를 만들지 않고 그 outbox를 되살린다")
    fun recoverDeadWithDeadOutbox() = runSuspend {
        val notification = deadNotification()
        val deadOutbox = outbox(notification)
            .markPublishing(NOW, "publisher-1")
            .markDead("broker down")
        val notificationPersistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val republishPersistence = republishPersistence(notification, deadOutbox)
        val serializer = FakeEventSerializer()
        val service = service(notificationPersistence, republishPersistence, serializer = serializer)

        val result = service.recoverDead(
            RecoverDeadNotificationCommand(notification.id, "operator retry")
        )

        assertEquals(deadOutbox.id, result.outboxId)
        val revived = republishPersistence.outboxes.single()
        assertEquals(deadOutbox.id, revived.id)
        assertEquals(NotificationOutboxStatus.PENDING, revived.outboxStatus)
        assertEquals(emptyList(), serializer.messages)
    }

    @Test
    @DisplayName("발행을 기다리거나 발행 중인 outbox가 있는 DEAD notification은 복구하지 않는다")
    fun rejectRecoveryWithLiveOutbox() {
        val notification = deadNotification()
        val notificationPersistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val pending = outbox(notification)

        listOf(pending, pending.markPublishing(NOW, "publisher-1")).forEach { live ->
            val republishPersistence = republishPersistence(notification, live)
            val service = service(notificationPersistence, republishPersistence)

            val failure = assertFailsWith<InvalidNotificationStateException> {
                runSuspend {
                    service.recoverDead(RecoverDeadNotificationCommand(notification.id, "operator retry"))
                }
            }

            assertEquals(NotificationStatus.DEAD, failure.currentStatus)
            assertEquals(emptyList(), republishPersistence.requested)
        }
    }

    @Test
    @DisplayName("조회한 뒤 notification이 바뀌었으면 실패한다")
    fun recoverDeadMismatch() {
        val notification = deadNotification()
        val notificationPersistence = FakeNotificationPersistencePort().also { it.put(notification) }
        val republishPersistence = republishPersistence(notification).also {
            it.conflicting += notification.id
        }
        val service = service(notificationPersistence, republishPersistence)

        assertFailsWith<InvalidNotificationStateException> {
            runSuspend {
                service.recoverDead(
                    RecoverDeadNotificationCommand(notification.id, "operator retry")
                )
            }
        }

        assertEquals(emptyList(), republishPersistence.requested)
        assertEquals(emptyList(), republishPersistence.outboxes)
    }

    private fun service(
        notificationPersistence: FakeNotificationPersistencePort,
        republishPersistence: FakeNotificationRepublishPersistencePort =
            FakeNotificationRepublishPersistencePort(emptyList()),
        adminPersistence: FakeNotificationAdminPersistencePort =
            FakeNotificationAdminPersistencePort(notificationPersistence),
        serializer: FakeEventSerializer = FakeEventSerializer(),
    ): NotificationAdminService {
        return NotificationAdminService(
            notificationPersistencePort = notificationPersistence,
            adminPersistencePort = adminPersistence,
            republishPersistencePort = republishPersistence,
            eventSerializer = serializer,
            policy = RequestNotificationPolicy(
                dedupeTtl = java.time.Duration.ofMinutes(10),
                dispatchTopic = "notification.dispatch",
            ),
            clock = CLOCK,
        )
    }

    private fun republishPersistence(
        notification: Notification,
        unpublishedOutbox: NotificationOutbox? = null,
    ): FakeNotificationRepublishPersistencePort {
        return FakeNotificationRepublishPersistencePort(
            listOf(
                StalledNotification(
                    notification = notification,
                    republishCount = 0,
                    unpublishedOutbox = unpublishedOutbox,
                    lastPublishedAt = null,
                ),
            ),
        )
    }

    private fun outbox(notification: Notification): NotificationOutbox {
        return NotificationOutbox.create(
            notificationId = notification.id,
            topic = "notification.dispatch",
            partitionKey = notification.recipientId,
            eventPayload = "payload",
            now = NOW,
        )
    }

    private fun deadNotification(): Notification {
        return requestedNotification("request-dead")
            .markProcessing(NOW.plusSeconds(2), "worker-1")
            .markFailed(NOW.plusSeconds(3), "invalid recipient")
            .markDead(NOW.plusSeconds(4), "invalid recipient")
    }

    private fun requestedNotification(requestId: String): Notification {
        return Notification.request(
            requestId = requestId,
            requester = REQUESTER,
            channel = NotificationChannel.SLACK,
            recipientId = "user-1",
            message = MESSAGE,
            origin = NotificationOrigin.NONE,
            now = NOW,
        )
    }
}
