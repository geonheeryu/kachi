package me.rgunny.kachi.notification.application.port.inbound.outbox

import me.rgunny.kachi.notification.application.port.inbound.outbox.model.DeadNotificationOutboxQuery
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.NotificationOutboxAdminResult
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.RecoverNotificationOutboxCommand
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.RecoverNotificationOutboxResult

/**
 * 발행을 끝내 실패한 dispatch outbox의 운영 use case.
 */
interface NotificationOutboxAdminUseCase {

    suspend fun findDead(query: DeadNotificationOutboxQuery): NotificationOutboxAdminResult

    /**
     * `DEAD` outbox를 `PENDING`으로, 그 알림을 `REQUESTED`로 함께 되돌리는 함수.
     *
     * 알림이 `PUBLISH_FAILED`가 아니면 상태 충돌로 실패한다.
     */
    suspend fun recover(command: RecoverNotificationOutboxCommand): RecoverNotificationOutboxResult
}
