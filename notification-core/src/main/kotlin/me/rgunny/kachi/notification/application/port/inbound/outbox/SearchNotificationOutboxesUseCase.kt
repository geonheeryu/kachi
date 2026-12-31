package me.rgunny.kachi.notification.application.port.inbound.outbox

import me.rgunny.kachi.notification.application.port.inbound.outbox.model.NotificationOutboxSearchPage
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.NotificationOutboxSearchQuery

/**
 * 관리자가 알림 outbox를 찾는 입력 포트.
 */
interface SearchNotificationOutboxesUseCase {

    /**
     * 고른 조건에 모두 드는 알림 outbox를 최근에 만든 순으로 한 페이지 찾는 함수.
     */
    suspend fun search(query: NotificationOutboxSearchQuery): NotificationOutboxSearchPage
}
