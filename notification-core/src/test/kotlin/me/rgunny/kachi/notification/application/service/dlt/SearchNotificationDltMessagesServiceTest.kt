package me.rgunny.kachi.notification.application.service.dlt

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import me.rgunny.kachi.notification.application.port.inbound.dlt.model.NotificationDltMessageSearchPage
import me.rgunny.kachi.notification.application.port.inbound.dlt.model.NotificationDltMessageSearchQuery
import me.rgunny.kachi.notification.application.port.inbound.dlt.model.NotificationDltMessageSummary
import me.rgunny.kachi.notification.application.port.outbound.dlt.model.NotificationDltMessageSearchCursor
import me.rgunny.kachi.notification.application.port.outbound.dlt.model.NotificationDltMessageSearchFilter
import me.rgunny.kachi.notification.application.service.runSuspend
import me.rgunny.kachi.notification.domain.NotificationDltMessage
import me.rgunny.kachi.notification.domain.NotificationDltMessageStatus
import me.rgunny.kachi.notification.fake.FakeNotificationDltMessageSearchPersistencePort
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.DISPATCH_TOPIC
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.NOW
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("SearchNotificationDltMessagesService 단위 테스트")
class SearchNotificationDltMessagesServiceTest {

    private val messages = (0L..4L).map(::message)
    private val searchPort = FakeNotificationDltMessageSearchPersistencePort(messages)
    private val service = SearchNotificationDltMessagesService(searchPort)

    @Test
    @DisplayName("고른 조건과 이어 읽을 위치를 그대로 DLT 저장소에 넘긴다")
    fun passConditions() = runSuspend {
        val after = NotificationDltMessageSearchCursor(messages[1].deadLetteredAt, messages[1].id)

        service.search(NotificationDltMessageSearchQuery(FILTER, after, size = 2))

        assertEquals(listOf<Pair<NotificationDltMessageSearchFilter, NotificationDltMessageSearchCursor?>>(FILTER to after), searchPort.searched)
    }

    @Test
    @DisplayName("다음 DLT 메시지가 있으면 돌려준 마지막 메시지의 위치를 돌려준다")
    fun searchUntilLastPage() = runSuspend {
        val first = service.search(NotificationDltMessageSearchQuery(FILTER, after = null, size = 2))
        val second = service.search(NotificationDltMessageSearchQuery(FILTER, first.next, size = 2))
        val last = service.search(NotificationDltMessageSearchQuery(FILTER, second.next, size = 2))

        assertEquals(NotificationDltMessageSearchCursor(messages[1].deadLetteredAt, messages[1].id), first.next)
        assertEquals(messages.map(NotificationDltMessageSummary::from), listOf(first, second, last).flatMap { it.messages })
        assertNull(last.next)
    }

    @Test
    @DisplayName("남은 DLT 메시지가 페이지 크기와 같으면 이어 읽을 위치가 없다")
    fun searchExactSize() = runSuspend {
        val page = service.search(NotificationDltMessageSearchQuery(FILTER, after = null, size = 5))

        assertEquals(5, page.messages.size)
        assertNull(page.next)
    }

    @Test
    @DisplayName("맞는 DLT 메시지가 없으면 빈 페이지를 돌려준다")
    fun searchNothing() = runSuspend {
        val service = SearchNotificationDltMessagesService(FakeNotificationDltMessageSearchPersistencePort(emptyList()))

        val page = service.search(NotificationDltMessageSearchQuery(FILTER, after = null, size = 2))

        assertEquals(NotificationDltMessageSearchPage(emptyList(), next = null), page)
    }

    @Test
    @DisplayName("한 번에 찾는 DLT 메시지가 1건에서 100건 사이가 아니면 거부한다")
    fun rejectSizeOutOfRange() {
        for (size in listOf(0, 101)) {
            assertFailsWith<IllegalArgumentException> { NotificationDltMessageSearchQuery(FILTER, after = null, size) }
        }
    }

    private fun message(secondsAgo: Long): NotificationDltMessage {
        return NotificationDltMessage.record(
            originalTopic = DISPATCH_TOPIC,
            originalPartition = 0,
            originalOffset = secondsAgo,
            originalTimestamp = null,
            dltTopic = "$DISPATCH_TOPIC.dlt",
            dltPartition = 0,
            dltOffset = secondsAgo,
            consumerGroup = null,
            messageKey = null,
            payload = "{}",
            exceptionFqcn = null,
            exceptionMessage = null,
            deadLetteredAt = NOW.minusSeconds(secondsAgo),
            storedAt = NOW,
        )
    }

    private companion object {
        val FILTER = NotificationDltMessageSearchFilter(
            statuses = setOf(NotificationDltMessageStatus.PENDING),
            from = NOW.minusSeconds(3600),
            until = NOW.plusSeconds(1),
        )
    }
}
