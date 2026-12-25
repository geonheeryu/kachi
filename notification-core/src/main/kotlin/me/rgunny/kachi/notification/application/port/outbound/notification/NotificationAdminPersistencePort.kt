package me.rgunny.kachi.notification.application.port.outbound.notification

import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationHistory
import me.rgunny.kachi.notification.domain.NotificationId

/**
 * Notification 운영 조회 port.
 */
interface NotificationAdminPersistencePort {

    /**
     * 최신 변경 시각 기준으로 DEAD notification을 조회한다.
     */
    suspend fun findDead(batchSize: Int): List<Notification>

    /**
     * notification 상태 전이 history를 생성 시각 오름차순으로 조회한다.
     */
    suspend fun findHistories(notificationId: NotificationId, batchSize: Int): List<NotificationHistory>
}
