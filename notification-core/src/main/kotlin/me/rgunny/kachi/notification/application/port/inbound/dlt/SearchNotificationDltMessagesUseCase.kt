package me.rgunny.kachi.notification.application.port.inbound.dlt

import me.rgunny.kachi.notification.application.port.inbound.dlt.model.NotificationDltMessageSearchPage
import me.rgunny.kachi.notification.application.port.inbound.dlt.model.NotificationDltMessageSearchQuery

/**
 * 관리자가 발송 DLT의 메시지를 찾는 입력 포트.
 */
interface SearchNotificationDltMessagesUseCase {

    /**
     * 고른 조건에 모두 드는 발송 DLT의 메시지를 최근에 들어온 순으로 한 페이지 찾는 함수.
     */
    suspend fun search(query: NotificationDltMessageSearchQuery): NotificationDltMessageSearchPage
}
