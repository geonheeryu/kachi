package me.rgunny.kachi.notification.service.fake

import me.rgunny.kachi.notification.application.port.inbound.received.ListReceivedNotificationsUseCase
import me.rgunny.kachi.notification.application.port.inbound.received.model.ReceivedNotificationPage
import me.rgunny.kachi.notification.application.port.inbound.received.model.ReceivedNotificationQuery

/**
 * 받은 조건을 기록하고 정해 둔 페이지를 돌려주는 받은 알림 조회 유스케이스.
 */
class RecordingListReceivedNotificationsUseCase : ListReceivedNotificationsUseCase {
    val queries = mutableListOf<ReceivedNotificationQuery>()
    var page = EMPTY_PAGE

    override suspend fun list(query: ReceivedNotificationQuery): ReceivedNotificationPage {
        queries += query
        return page
    }

    fun reset() {
        queries.clear()
        page = EMPTY_PAGE
    }

    private companion object {
        val EMPTY_PAGE = ReceivedNotificationPage(notifications = emptyList(), next = null)
    }
}
