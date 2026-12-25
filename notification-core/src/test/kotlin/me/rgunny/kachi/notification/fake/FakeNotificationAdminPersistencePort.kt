package me.rgunny.kachi.notification.fake

import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationAdminPersistencePort
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationHistory
import me.rgunny.kachi.notification.domain.NotificationId

class FakeNotificationAdminPersistencePort(
    private val notificationPersistencePort: FakeNotificationPersistencePort,
) : NotificationAdminPersistencePort {
    val histories: MutableMap<NotificationId, MutableList<NotificationHistory>> = mutableMapOf()

    override suspend fun findDead(batchSize: Int): List<Notification> {
        return notificationPersistencePort.notifications
            .filter { it.status == me.rgunny.kachi.notification.domain.NotificationStatus.DEAD }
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
