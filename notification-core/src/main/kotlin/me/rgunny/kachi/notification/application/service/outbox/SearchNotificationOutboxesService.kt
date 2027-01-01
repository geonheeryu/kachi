package me.rgunny.kachi.notification.application.service.outbox

import me.rgunny.kachi.notification.application.port.inbound.outbox.SearchNotificationOutboxesUseCase
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.NotificationOutboxSearchPage
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.NotificationOutboxSearchQuery
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.NotificationOutboxSummary
import me.rgunny.kachi.notification.application.port.outbound.outbox.NotificationOutboxSearchPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.outbox.model.NotificationOutboxSearchCursor

/**
 * 관리자가 고른 조건으로 알림 outbox를 찾는 서비스.
 */
class SearchNotificationOutboxesService(
    private val searchPersistencePort: NotificationOutboxSearchPersistencePort,
) : SearchNotificationOutboxesUseCase {

    override suspend fun search(query: NotificationOutboxSearchQuery): NotificationOutboxSearchPage {
        // 다음 페이지가 있는지 알려고 하나 더 읽음
        val found = searchPersistencePort.search(query.filter, query.after, query.size + 1)
        val page = found.take(query.size)

        return NotificationOutboxSearchPage(
            outboxes = page.map(NotificationOutboxSummary::from),
            next = page.lastOrNull()
                ?.takeIf { found.size > query.size }
                ?.let { NotificationOutboxSearchCursor(it.createdAt, it.id) },
        )
    }
}
