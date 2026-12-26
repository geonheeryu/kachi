package me.rgunny.kachi.notification.application.port.outbound.notification

import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationHistory
import me.rgunny.kachi.notification.domain.NotificationId

/**
 * Notification 운영 조회 port.
 */
interface NotificationAdminPersistencePort {

    /**
     * 보내지 못했거나 나갔는지 모르는 채 끝난 알림을 최근에 바뀐 순서로 조회하는 함수.
     *
     * `DEAD`와 `OUTCOME_UNKNOWN` 가운데 운영자가 다시 보내지 않은 것만 돌려준다.
     */
    suspend fun findUnresolved(batchSize: Int): List<Notification>

    /**
     * notification 상태 전이 history를 생성 시각 오름차순으로 조회한다.
     */
    suspend fun findHistories(notificationId: NotificationId, batchSize: Int): List<NotificationHistory>
}
