package me.rgunny.kachi.notification.application.service.dlt

import me.rgunny.kachi.notification.application.port.inbound.dlt.SearchNotificationDltMessagesUseCase
import me.rgunny.kachi.notification.application.port.inbound.dlt.model.NotificationDltMessageSearchPage
import me.rgunny.kachi.notification.application.port.inbound.dlt.model.NotificationDltMessageSearchQuery
import me.rgunny.kachi.notification.application.port.inbound.dlt.model.NotificationDltMessageSummary
import me.rgunny.kachi.notification.application.port.outbound.dlt.NotificationDltMessageSearchPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.dlt.model.NotificationDltMessageSearchCursor

/**
 * 관리자가 고른 조건으로 발송 DLT의 메시지를 찾는 서비스.
 */
class SearchNotificationDltMessagesService(
    private val searchPersistencePort: NotificationDltMessageSearchPersistencePort,
) : SearchNotificationDltMessagesUseCase {

    override suspend fun search(query: NotificationDltMessageSearchQuery): NotificationDltMessageSearchPage {
        // 다음 페이지가 있는지 알려고 하나 더 읽음
        val found = searchPersistencePort.search(query.filter, query.after, query.size + 1)
        val page = found.take(query.size)

        return NotificationDltMessageSearchPage(
            messages = page.map(NotificationDltMessageSummary::from),
            next = page.lastOrNull()
                ?.takeIf { found.size > query.size }
                ?.let { NotificationDltMessageSearchCursor(it.deadLetteredAt, it.id) },
        )
    }
}
