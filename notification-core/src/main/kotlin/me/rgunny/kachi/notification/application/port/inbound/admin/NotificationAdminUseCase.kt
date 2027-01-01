package me.rgunny.kachi.notification.application.port.inbound.admin

import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationHistoryQuery
import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationHistoryResult

/**
 * 알림의 상태 전이 history를 조회하는 운영 유스케이스.
 */
interface NotificationAdminUseCase {

    /**
     * 특정 notification의 상태 전이 history를 조회한다.
     */
    suspend fun findHistories(query: NotificationHistoryQuery): NotificationHistoryResult
}
