package me.rgunny.kachi.notification.application.port.outbound.notification

import me.rgunny.kachi.notification.application.port.outbound.notification.model.ReceivedNotificationCursor
import me.rgunny.kachi.notification.domain.Notification

/**
 * 수신자가 받은 알림을 조회하는 출력 포트.
 */
interface ReceivedNotificationPersistencePort {

    /**
     * 수신자에게 발송한 알림을 최근에 접수한 순으로 조회하는 함수.
     *
     * `SENT`만 돌려준다.
     * [after]보다 먼저 접수한 알림부터 돌려주고, null이면 가장 최근 알림부터 돌려준다.
     */
    suspend fun findReceived(
        recipientId: String,
        after: ReceivedNotificationCursor?,
        size: Int
    ): List<Notification>
}
