package me.rgunny.kachi.notification.application.port.outbound.notification

import me.rgunny.kachi.notification.domain.NotificationHistory
import me.rgunny.kachi.notification.domain.NotificationId

/**
 * 알림의 상태 전이 history를 읽는 운영 조회 port.
 */
interface NotificationAdminPersistencePort {

    /**
     * notification 상태 전이 history를 생성 시각 오름차순으로 조회한다.
     */
    suspend fun findHistories(notificationId: NotificationId, batchSize: Int): List<NotificationHistory>
}
