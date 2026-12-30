package me.rgunny.kachi.notification.application.service.search

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationSummary
import me.rgunny.kachi.notification.application.port.inbound.search.model.NotificationSearchPage
import me.rgunny.kachi.notification.application.port.inbound.search.model.NotificationSearchQuery
import me.rgunny.kachi.notification.application.port.outbound.notification.model.NotificationSearchCursor
import me.rgunny.kachi.notification.application.port.outbound.notification.model.NotificationSearchFilter
import me.rgunny.kachi.notification.application.service.runSuspend
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.domain.NotificationStatus
import me.rgunny.kachi.notification.fake.FakeNotificationPersistencePort
import me.rgunny.kachi.notification.fake.FakeNotificationSearchPersistencePort
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.MESSAGE
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.NOW
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.ORIGIN
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.RECIPIENT_ID
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.REQUESTER
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("SearchNotificationsService 단위 테스트")
class SearchNotificationsServiceTest {

    private val notifications = (0L..4L).map(::notification)
    private val searchPort = FakeNotificationSearchPersistencePort(notifications)
    private val notificationPort = FakeNotificationPersistencePort()
    private val service = SearchNotificationsService(searchPort, notificationPort)

    @Test
    @DisplayName("고른 조건과 이어 읽을 위치를 그대로 저장소에 넘긴다")
    fun passConditions() = runSuspend {
        val after = NotificationSearchCursor(notifications[1].requestedAt, notifications[1].id)

        service.search(NotificationSearchQuery(FILTER, after, size = 2))

        assertEquals(listOf<Pair<NotificationSearchFilter, NotificationSearchCursor?>>(FILTER to after), searchPort.searched)
    }

    @Test
    @DisplayName("다음 알림이 있으면 돌려준 마지막 알림의 위치를 돌려준다")
    fun searchUntilLastPage() = runSuspend {
        val first = service.search(NotificationSearchQuery(FILTER, after = null, size = 2))
        val second = service.search(NotificationSearchQuery(FILTER, first.next, size = 2))
        val last = service.search(NotificationSearchQuery(FILTER, second.next, size = 2))

        assertEquals(NotificationSearchCursor(notifications[1].requestedAt, notifications[1].id), first.next)
        assertEquals(notifications.map(NotificationSummary::from), listOf(first, second, last).flatMap { it.notifications })
        assertNull(last.next)
    }

    @Test
    @DisplayName("남은 알림이 페이지 크기와 같으면 이어 읽을 위치가 없다")
    fun searchExactSize() = runSuspend {
        val page = service.search(NotificationSearchQuery(FILTER, after = null, size = 5))

        assertEquals(5, page.notifications.size)
        assertNull(page.next)
    }

    @Test
    @DisplayName("맞는 알림이 없으면 빈 페이지를 돌려준다")
    fun searchNothing() = runSuspend {
        val service = SearchNotificationsService(FakeNotificationSearchPersistencePort(emptyList()), notificationPort)

        val page = service.search(NotificationSearchQuery(FILTER, after = null, size = 2))

        assertEquals(NotificationSearchPage(emptyList(), next = null), page)
    }

    @Test
    @DisplayName("한 번에 찾는 건수가 1에서 100 사이가 아니면 거부한다")
    fun rejectSizeOutOfRange() {
        for (size in listOf(0, 101)) {
            assertFailsWith<IllegalArgumentException> { NotificationSearchQuery(FILTER, after = null, size) }
        }
    }

    @Test
    @DisplayName("요청 식별자로 알림 한 건을 찾는다")
    fun findByRequestId() = runSuspend {
        notifications.forEach(notificationPort::put)

        assertEquals(NotificationSummary.from(notifications[2]), service.findByRequestId("request-2"))
    }

    @Test
    @DisplayName("요청 식별자에 맞는 알림이 없으면 null을 돌려준다")
    fun findUnknownRequestId() = runSuspend {
        assertNull(service.findByRequestId("request-unknown"))
    }

    @Test
    @DisplayName("빈 요청 식별자는 저장소를 부르지 않고 거부한다")
    fun rejectBlankRequestId() {
        // 저장소를 불렀다면 찾았을 알림
        notificationPort.notificationsByRequestId[" "] = notifications.first()

        assertFailsWith<IllegalArgumentException> { runSuspend { service.findByRequestId(" ") } }
    }

    private fun notification(secondsAgo: Long): Notification {
        return Notification.request(
            requestId = "request-$secondsAgo",
            requester = REQUESTER,
            channel = NotificationChannel.SLACK,
            recipientId = RECIPIENT_ID,
            message = MESSAGE,
            origin = ORIGIN,
            now = NOW.minusSeconds(secondsAgo),
        )
    }

    private companion object {
        val FILTER = NotificationSearchFilter(
            statuses = setOf(NotificationStatus.DEAD),
            channel = NotificationChannel.SLACK,
            recipientId = RECIPIENT_ID,
            failureReason = "rate limited",
            excludeResent = true,
            from = NOW.minusSeconds(3600),
            until = NOW.plusSeconds(1),
        )
    }
}
