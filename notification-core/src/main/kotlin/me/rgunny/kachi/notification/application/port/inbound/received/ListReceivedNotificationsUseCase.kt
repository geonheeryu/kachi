package me.rgunny.kachi.notification.application.port.inbound.received

import me.rgunny.kachi.notification.application.port.inbound.received.model.ReceivedNotificationPage
import me.rgunny.kachi.notification.application.port.inbound.received.model.ReceivedNotificationQuery

/**
 * 사용자가 받은 알림을 나눠 조회하는 입력 포트.
 */
interface ListReceivedNotificationsUseCase {

    suspend fun list(query: ReceivedNotificationQuery): ReceivedNotificationPage
}
