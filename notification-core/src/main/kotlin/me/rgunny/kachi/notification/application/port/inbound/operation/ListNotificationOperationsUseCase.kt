package me.rgunny.kachi.notification.application.port.inbound.operation

import me.rgunny.kachi.notification.application.port.inbound.operation.model.NotificationOperationPage
import me.rgunny.kachi.notification.application.port.inbound.operation.model.NotificationOperationQuery

/**
 * 관리자의 조작 기록을 나눠 조회하는 입력 포트.
 */
interface ListNotificationOperationsUseCase {

    suspend fun list(query: NotificationOperationQuery): NotificationOperationPage
}
