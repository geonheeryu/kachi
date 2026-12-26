package me.rgunny.kachi.notification.fake

import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationAdminPersistencePort
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationHistory
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.NotificationStatus

class FakeNotificationAdminPersistencePort(
    private val notificationPersistencePort: FakeNotificationPersistencePort,
) : NotificationAdminPersistencePort {
    val histories: MutableMap<NotificationId, MutableList<NotificationHistory>> = mutableMapOf()

    override suspend fun findUnresolved(batchSize: Int): List<Notification> {
        return notificationPersistencePort.notifications
            .filter { it.status in setOf(NotificationStatus.DEAD, NotificationStatus.OUTCOME_UNKNOWN) && it.resendCount == 0 }
            .sortedByDescending { it.updatedAt }
            .take(batchSize)
    }

    override suspend fun findHistories(
        notificationId: NotificationId,
        batchSize: Int,
    ): List<NotificationHistory> {
        return histories[notificationId].orEmpty()
            .sortedBy { it.createdAt }
            .take(batchSize)
    }
}
