package me.rgunny.kachi.notification.service.fake

import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationSummary
import me.rgunny.kachi.notification.application.port.inbound.search.SearchNotificationsUseCase
import me.rgunny.kachi.notification.application.port.inbound.search.model.NotificationSearchPage
import me.rgunny.kachi.notification.application.port.inbound.search.model.NotificationSearchQuery

/**
 * 받은 조건을 기록하고 정해 둔 알림을 돌려주는 알림 검색 유스케이스.
 */
class RecordingSearchNotificationsUseCase : SearchNotificationsUseCase {
    val queries = mutableListOf<NotificationSearchQuery>()
    val requestIds = mutableListOf<String>()
    var page = EMPTY_PAGE
    var found: NotificationSummary? = null

    override suspend fun search(query: NotificationSearchQuery): NotificationSearchPage {
        queries += query
        return page
    }

    override suspend fun findByRequestId(requestId: String): NotificationSummary? {
        requestIds += requestId
        return found
    }

    fun reset() {
        queries.clear()
        requestIds.clear()
        page = EMPTY_PAGE
        found = null
    }

    private companion object {
        val EMPTY_PAGE = NotificationSearchPage(notifications = emptyList(), next = null)
    }
}
