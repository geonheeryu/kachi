package me.rgunny.kachi.notification.service.fake

import me.rgunny.kachi.notification.application.port.inbound.dlt.SearchNotificationDltMessagesUseCase
import me.rgunny.kachi.notification.application.port.inbound.dlt.model.NotificationDltMessageSearchPage
import me.rgunny.kachi.notification.application.port.inbound.dlt.model.NotificationDltMessageSearchQuery

/**
 * 받은 조건을 기록하고 정해 둔 페이지를 돌려주는 발송 DLT의 메시지 검색 유스케이스.
 */
class RecordingSearchNotificationDltMessagesUseCase : SearchNotificationDltMessagesUseCase {
    val queries = mutableListOf<NotificationDltMessageSearchQuery>()
    var page = EMPTY_PAGE

    override suspend fun search(query: NotificationDltMessageSearchQuery): NotificationDltMessageSearchPage {
        queries += query
        return page
    }

    fun reset() {
        queries.clear()
        page = EMPTY_PAGE
    }

    private companion object {
        val EMPTY_PAGE = NotificationDltMessageSearchPage(messages = emptyList(), next = null)
    }
}
