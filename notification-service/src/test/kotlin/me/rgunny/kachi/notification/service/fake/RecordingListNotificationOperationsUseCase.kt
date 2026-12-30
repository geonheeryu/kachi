package me.rgunny.kachi.notification.service.fake

import me.rgunny.kachi.notification.application.port.inbound.operation.ListNotificationOperationsUseCase
import me.rgunny.kachi.notification.application.port.inbound.operation.model.NotificationOperationPage
import me.rgunny.kachi.notification.application.port.inbound.operation.model.NotificationOperationQuery

/**
 * 받은 조건을 기록하고 정해 둔 페이지를 돌려주는 조작 기록 조회 유스케이스.
 */
class RecordingListNotificationOperationsUseCase : ListNotificationOperationsUseCase {
    val queries = mutableListOf<NotificationOperationQuery>()
    var page = EMPTY_PAGE

    override suspend fun list(query: NotificationOperationQuery): NotificationOperationPage {
        queries += query
        return page
    }

    fun reset() {
        queries.clear()
        page = EMPTY_PAGE
    }

    private companion object {
        val EMPTY_PAGE = NotificationOperationPage(operations = emptyList(), next = null)
    }
}
