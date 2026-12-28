package me.rgunny.kachi.notification.application.service.received

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import me.rgunny.kachi.notification.application.port.inbound.received.model.ReceivedNotification
import me.rgunny.kachi.notification.application.port.inbound.received.model.ReceivedNotificationQuery
import me.rgunny.kachi.notification.application.service.runSuspend
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.fake.FakeReceivedNotificationPersistencePort
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.MESSAGE
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.NOW
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.ORIGIN
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.RECIPIENT_ID
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.REQUESTER
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("ListReceivedNotificationsService 단위 테스트")
class ListReceivedNotificationsServiceTest {

    private val notifications = (0L..4L).map(::sentNotification)
    private val service = ListReceivedNotificationsService(FakeReceivedNotificationPersistencePort(notifications))

    @Test
    @DisplayName("next를 이어 넣으면 마지막 페이지까지 모두 읽는다")
    fun listUntilLastPage() = runSuspend {
        val first = service.list(ReceivedNotificationQuery(RECIPIENT_ID, after = null, size = 2))
        val second = service.list(ReceivedNotificationQuery(RECIPIENT_ID, first.next, size = 2))
        val last = service.list(ReceivedNotificationQuery(RECIPIENT_ID, second.next, size = 2))

        assertEquals(
            notifications.map { it.id },
            listOf(first, second, last).flatMap { page -> page.notifications.map { it.notificationId } }
        )
        assertNull(last.next)
    }

    @Test
    @DisplayName("남은 알림이 페이지 크기와 같으면 다음 페이지가 없다")
    fun listExactSize() = runSuspend {
        val page = service.list(ReceivedNotificationQuery(RECIPIENT_ID, after = null, size = 5))

        assertEquals(5, page.notifications.size)
        assertNull(page.next)
    }

    @Test
    @DisplayName("화면에 보일 값만 옮긴다")
    fun mapToView() = runSuspend {
        val page = service.list(ReceivedNotificationQuery(RECIPIENT_ID, after = null, size = 1))

        assertEquals(
            ReceivedNotification(notifications[0].id, NotificationChannel.SLACK, listOf("tesla"), MESSAGE, NOW),
            page.notifications.single()
        )
    }

    @Test
    @DisplayName("한 번에 1건부터 100건까지만 조회한다")
    fun rejectSizeOutOfRange() {
        for (size in listOf(0, 101)) {
            assertFailsWith<IllegalArgumentException> { ReceivedNotificationQuery(RECIPIENT_ID, after = null, size = size) }
        }
    }

    private fun sentNotification(secondsAgo: Long): Notification {
        val requestedAt = NOW.minusSeconds(secondsAgo)
        return Notification.request(
            requestId = "request-$secondsAgo",
            requester = REQUESTER,
            channel = NotificationChannel.SLACK,
            recipientId = RECIPIENT_ID,
            message = MESSAGE,
            origin = ORIGIN,
            now = requestedAt
        )
            .markProcessing(requestedAt, "worker-1")
            .markSent(requestedAt)
    }
}
