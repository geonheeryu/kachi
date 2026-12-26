package me.rgunny.kachi.notification.application.port.inbound.admin

import me.rgunny.kachi.notification.application.port.inbound.admin.model.UnresolvedNotificationQuery
import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationAdminResult
import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationHistoryQuery
import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationHistoryResult
import me.rgunny.kachi.notification.application.port.inbound.admin.model.RecoverDeadNotificationCommand
import me.rgunny.kachi.notification.application.port.inbound.admin.model.RecoverDeadNotificationResult

/**
 * Notification 현재 상태 document와 상태 history 운영 use case.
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

    /**
     * 자동 재시도 종료 상태인 DEAD notification을 운영자 판단으로 다시 dispatch 발행 대기 상태로 되돌린다.
     */
    suspend fun recoverDead(command: RecoverDeadNotificationCommand): RecoverDeadNotificationResult
}
