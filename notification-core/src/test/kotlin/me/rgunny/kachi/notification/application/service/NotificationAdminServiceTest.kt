package me.rgunny.kachi.notification.application.service

import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationHistoryQuery
import me.rgunny.kachi.notification.application.port.inbound.admin.model.UnresolvedNotificationQuery
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.domain.NotificationStatus
import me.rgunny.kachi.notification.fake.FakeNotificationAdminPersistencePort
import me.rgunny.kachi.notification.fake.FakeNotificationPersistencePort
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.MESSAGE
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.NOW
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.REQUESTER
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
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
        val service = NotificationAdminService(FakeNotificationAdminPersistencePort(notificationPersistence))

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
        val service = NotificationAdminService(adminPersistence)

        val result = service.findHistories(NotificationHistoryQuery(notification.id, batchSize = 10))

        assertEquals(3, result.histories.size)
        assertEquals(NotificationStatus.REQUESTED, result.histories.first().fromStatus)
        assertEquals(NotificationStatus.DEAD, result.histories.last().toStatus)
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
