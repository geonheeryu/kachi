package me.rgunny.kachi.notification.application.service.search

import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationSummary
import me.rgunny.kachi.notification.application.port.inbound.search.SearchNotificationsUseCase
import me.rgunny.kachi.notification.application.port.inbound.search.model.NotificationSearchPage
import me.rgunny.kachi.notification.application.port.inbound.search.model.NotificationSearchQuery
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationSearchPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.notification.model.NotificationSearchCursor

/**
 * 관리자가 고른 조건이나 요청 식별자로 알림을 찾는 서비스.
 */
class SearchNotificationsService(
    private val searchPersistencePort: NotificationSearchPersistencePort,
    private val notificationPersistencePort: NotificationPersistencePort,
) : SearchNotificationsUseCase {

    override suspend fun search(query: NotificationSearchQuery): NotificationSearchPage {
        // 다음 페이지가 있는지 알려고 하나 더 읽음
        val found = searchPersistencePort.search(query.filter, query.after, query.size + 1)
        val page = found.take(query.size)

        return NotificationSearchPage(
            notifications = page.map(NotificationSummary::from),
            next = page.lastOrNull()
                ?.takeIf { found.size > query.size }
                ?.let { NotificationSearchCursor(it.requestedAt, it.id) },
        )
    }

    override suspend fun findByRequestId(requestId: String): NotificationSummary? {
        require(requestId.isNotBlank()) { "requestId must not be blank" }

        return notificationPersistencePort.findByRequestId(requestId)?.let(NotificationSummary::from)
    }
}
