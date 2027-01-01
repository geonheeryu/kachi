package me.rgunny.kachi.notification.application.service.outbox

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.NotificationOutboxSearchPage
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.NotificationOutboxSearchQuery
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.NotificationOutboxSummary
import me.rgunny.kachi.notification.application.port.outbound.outbox.model.NotificationOutboxSearchCursor
import me.rgunny.kachi.notification.application.port.outbound.outbox.model.NotificationOutboxSearchFilter
import me.rgunny.kachi.notification.application.service.runSuspend
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.NotificationOutbox
import me.rgunny.kachi.notification.domain.NotificationOutboxStatus
import me.rgunny.kachi.notification.fake.FakeNotificationOutboxSearchPersistencePort
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.DISPATCH_TOPIC
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.NOW
import me.rgunny.kachi.notification.fixture.NotificationTestFixture.RECIPIENT_ID
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("SearchNotificationOutboxesService 단위 테스트")
class SearchNotificationOutboxesServiceTest {

    private val outboxes = (0L..4L).map(::outbox)
    private val searchPort = FakeNotificationOutboxSearchPersistencePort(outboxes)
    private val service = SearchNotificationOutboxesService(searchPort)

    @Test
    @DisplayName("고른 조건과 이어 읽을 위치를 그대로 outbox 저장소에 넘긴다")
    fun passConditions() = runSuspend {
        val after = NotificationOutboxSearchCursor(outboxes[1].createdAt, outboxes[1].id)

        service.search(NotificationOutboxSearchQuery(FILTER, after, size = 2))

        assertEquals(listOf<Pair<NotificationOutboxSearchFilter, NotificationOutboxSearchCursor?>>(FILTER to after), searchPort.searched)
    }

    @Test
    @DisplayName("다음 outbox가 있으면 돌려준 마지막 outbox의 위치를 돌려준다")
    fun searchUntilLastPage() = runSuspend {
        val first = service.search(NotificationOutboxSearchQuery(FILTER, after = null, size = 2))
        val second = service.search(NotificationOutboxSearchQuery(FILTER, first.next, size = 2))
        val last = service.search(NotificationOutboxSearchQuery(FILTER, second.next, size = 2))

        assertEquals(NotificationOutboxSearchCursor(outboxes[1].createdAt, outboxes[1].id), first.next)
        assertEquals(outboxes.map(NotificationOutboxSummary::from), listOf(first, second, last).flatMap { it.outboxes })
        assertNull(last.next)
    }

    @Test
    @DisplayName("남은 outbox가 페이지 크기와 같으면 이어 읽을 위치가 없다")
    fun searchExactSize() = runSuspend {
        val page = service.search(NotificationOutboxSearchQuery(FILTER, after = null, size = 5))

        assertEquals(5, page.outboxes.size)
        assertNull(page.next)
    }

    @Test
    @DisplayName("맞는 outbox가 없으면 빈 페이지를 돌려준다")
    fun searchNothing() = runSuspend {
        val service = SearchNotificationOutboxesService(FakeNotificationOutboxSearchPersistencePort(emptyList()))

        val page = service.search(NotificationOutboxSearchQuery(FILTER, after = null, size = 2))

        assertEquals(NotificationOutboxSearchPage(emptyList(), next = null), page)
    }

    @Test
    @DisplayName("한 번에 찾는 outbox가 1건에서 100건 사이가 아니면 거부한다")
    fun rejectSizeOutOfRange() {
        for (size in listOf(0, 101)) {
            assertFailsWith<IllegalArgumentException> { NotificationOutboxSearchQuery(FILTER, after = null, size) }
        }
    }

    private fun outbox(secondsAgo: Long): NotificationOutbox {
        return NotificationOutbox.create(
            notificationId = NotificationId.newId(),
            topic = DISPATCH_TOPIC,
            partitionKey = RECIPIENT_ID,
            eventPayload = "{}",
            now = NOW.minusSeconds(secondsAgo),
        )
    }

    private companion object {
        val FILTER = NotificationOutboxSearchFilter(
            statuses = setOf(NotificationOutboxStatus.DEAD),
            from = NOW.minusSeconds(3600),
            until = NOW.plusSeconds(1),
        )
    }
}
