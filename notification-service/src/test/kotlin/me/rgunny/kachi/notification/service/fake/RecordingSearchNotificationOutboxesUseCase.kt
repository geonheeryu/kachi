package me.rgunny.kachi.notification.service.fake

import me.rgunny.kachi.notification.application.port.inbound.outbox.SearchNotificationOutboxesUseCase
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.NotificationOutboxSearchPage
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.NotificationOutboxSearchQuery

/**
 * 받은 조건을 기록하고 정해 둔 페이지를 돌려주는 알림 outbox 검색 유스케이스.
 */
class RecordingSearchNotificationOutboxesUseCase : SearchNotificationOutboxesUseCase {
    val queries = mutableListOf<NotificationOutboxSearchQuery>()
    var page = EMPTY_PAGE

    override suspend fun search(query: NotificationOutboxSearchQuery): NotificationOutboxSearchPage {
        queries += query
        return page
    }

    fun reset() {
        queries.clear()
        page = EMPTY_PAGE
    }

    private companion object {
        val EMPTY_PAGE = NotificationOutboxSearchPage(outboxes = emptyList(), next = null)
    }
}
