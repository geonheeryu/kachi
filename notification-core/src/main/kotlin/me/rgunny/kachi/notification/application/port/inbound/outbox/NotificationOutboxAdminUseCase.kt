package me.rgunny.kachi.notification.application.port.inbound.outbox

import java.util.UUID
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
     * 발송 중이거나 끝난 알림의 outbox면 상태 충돌로 실패한다.
     */
    suspend fun recover(command: RecoverNotificationOutboxCommand): RecoverNotificationOutboxResult

    /**
     * `DEAD` outbox를 `PENDING`으로, 그 알림을 `REQUESTED`로 되돌리고 [adminId]가 한 조작의 기록을 함께 저장하는 함수.
     *
     * [reason]은 기록과 알림의 상태 이력에 남는다.
     * 발송 중이거나 끝난 알림의 outbox면 상태 충돌로 실패한다.
     * 기록을 저장하지 못하면 복구도 하지 않는다.
     */
    suspend fun recover(
        command: RecoverNotificationOutboxCommand,
        adminId: UUID,
        reason: String,
    ): RecoverNotificationOutboxResult
}
