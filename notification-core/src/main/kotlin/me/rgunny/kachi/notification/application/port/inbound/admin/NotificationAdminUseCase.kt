package me.rgunny.kachi.notification.application.port.inbound.admin

import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationAdminResult
import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationHistoryQuery
import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationHistoryResult
import me.rgunny.kachi.notification.application.port.inbound.admin.model.UnresolvedNotificationQuery

/**
 * 알림의 현재 상태와 상태 전이 history를 조회하는 운영 유스케이스.
 */
interface NotificationAdminUseCase {

    /**
     * 보내지 못했거나 나갔는지 모르는 채 끝난 알림을 최근에 바뀐 순서로 조회하는 함수.
     */
    suspend fun findUnresolved(query: UnresolvedNotificationQuery): NotificationAdminResult

    /**
     * 특정 notification의 상태 전이 history를 조회한다.
     */
    suspend fun findHistories(query: NotificationHistoryQuery): NotificationHistoryResult
}
