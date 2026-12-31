package me.rgunny.kachi.notification.application.port.inbound.dlt

import java.util.UUID
import me.rgunny.kachi.notification.application.port.inbound.dlt.model.DiscardNotificationDltMessageCommand
import me.rgunny.kachi.notification.application.port.inbound.dlt.model.DiscardNotificationDltMessageResult
import me.rgunny.kachi.notification.application.port.inbound.dlt.model.NotificationDltMessageDetail
import me.rgunny.kachi.notification.application.port.inbound.dlt.model.NotificationDltMessageAdminResult
import me.rgunny.kachi.notification.application.port.inbound.dlt.model.NotificationDltMessageQuery
import me.rgunny.kachi.notification.domain.NotificationDltMessageId

/**
 * Notification dispatch DLT 메시지 운영 use case.
 */
interface NotificationDltMessageAdminUseCase {

    suspend fun find(query: NotificationDltMessageQuery): NotificationDltMessageAdminResult

    suspend fun get(messageId: NotificationDltMessageId): NotificationDltMessageDetail

    suspend fun discard(command: DiscardNotificationDltMessageCommand): DiscardNotificationDltMessageResult

    /**
     * `PENDING` DLT 메시지를 폐기하고 [adminId]가 한 조작의 기록을 함께 저장하는 함수.
     *
     * 이미 처리한 메시지면 상태 충돌로 실패한다.
     * 기록을 저장하지 못하면 폐기도 하지 않는다.
     */
    suspend fun discard(
        command: DiscardNotificationDltMessageCommand,
        adminId: UUID,
    ): DiscardNotificationDltMessageResult
}
