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
     * 순서는 접수 시각의 내림차순이고, 시각이 같으면 식별자의 내림차순이다.
     * 이 순서에서 [after] 다음 알림부터 돌려주고, null이면 처음부터 돌려준다.
     */
    suspend fun findReceived(
        recipientId: String,
        after: ReceivedNotificationCursor?,
        size: Int
    ): List<Notification>
}
