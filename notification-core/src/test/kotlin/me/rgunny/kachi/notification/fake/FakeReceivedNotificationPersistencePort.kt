package me.rgunny.kachi.notification.fake

import me.rgunny.kachi.notification.application.port.outbound.notification.ReceivedNotificationPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.notification.model.ReceivedNotificationCursor
import me.rgunny.kachi.notification.domain.Notification

/**
 * 최근 순으로 넣은 알림을 돌려주는 [ReceivedNotificationPersistencePort]의 대역.
 */
class FakeReceivedNotificationPersistencePort(
    private val notifications: List<Notification>
) : ReceivedNotificationPersistencePort {

    override suspend fun findReceived(
        recipientId: String,
        after: ReceivedNotificationCursor?,
        size: Int
    ): List<Notification> {
        return notifications
            .filter { it.recipientId == recipientId }
            .dropWhile { after != null && it.id != after.notificationId }
            .drop(if (after == null) 0 else 1)
            .take(size)
    }
}
