package me.rgunny.kachi.notification.application.port.inbound.search

import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationSummary
import me.rgunny.kachi.notification.application.port.inbound.search.model.NotificationSearchPage
import me.rgunny.kachi.notification.application.port.inbound.search.model.NotificationSearchQuery

/**
 * 관리자가 알림을 찾는 입력 포트.
 */
interface SearchNotificationsUseCase {

    /**
     * 고른 조건에 모두 드는 알림을 최근에 접수한 순으로 한 페이지 찾는 함수.
     */
    suspend fun search(query: NotificationSearchQuery): NotificationSearchPage

    /**
     * 요청 식별자의 알림을 찾는 함수(없으면 null).
     */
    suspend fun findByRequestId(requestId: String): NotificationSummary?
}
