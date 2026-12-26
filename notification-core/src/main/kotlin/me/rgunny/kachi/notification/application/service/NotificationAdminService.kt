package me.rgunny.kachi.notification.application.service

import me.rgunny.kachi.notification.application.port.inbound.admin.NotificationAdminUseCase
import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationAdminResult
import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationHistoryQuery
import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationHistoryResult
import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationHistorySummary
import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationSummary
import me.rgunny.kachi.notification.application.port.inbound.admin.model.UnresolvedNotificationQuery
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationAdminPersistencePort

/**
 * 알림의 현재 상태와 상태 전이 history를 조회하는 운영 application service.
 */
class NotificationAdminService(
    private val adminPersistencePort: NotificationAdminPersistencePort,
) : NotificationAdminUseCase {

    override suspend fun findUnresolved(query: UnresolvedNotificationQuery): NotificationAdminResult {
        val notifications = adminPersistencePort.findUnresolved(query.batchSize)
            .map(NotificationSummary::from)

        return NotificationAdminResult(notifications)
    }

    override suspend fun findHistories(query: NotificationHistoryQuery): NotificationHistoryResult {
        val histories = adminPersistencePort.findHistories(query.notificationId, query.batchSize)
            .map(NotificationHistorySummary::from)

        return NotificationHistoryResult(histories)
    }
}
