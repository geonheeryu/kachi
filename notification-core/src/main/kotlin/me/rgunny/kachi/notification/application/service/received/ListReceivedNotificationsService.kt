package me.rgunny.kachi.notification.application.service.received

import me.rgunny.kachi.notification.application.port.inbound.received.ListReceivedNotificationsUseCase
import me.rgunny.kachi.notification.application.port.inbound.received.model.ReceivedNotification
import me.rgunny.kachi.notification.application.port.inbound.received.model.ReceivedNotificationPage
import me.rgunny.kachi.notification.application.port.inbound.received.model.ReceivedNotificationQuery
import me.rgunny.kachi.notification.application.port.outbound.notification.ReceivedNotificationPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.notification.model.ReceivedNotificationCursor

/**
 * 사용자가 받은 알림을 나눠 조회하는 서비스.
 */
class ListReceivedNotificationsService(
    private val receivedNotificationPersistencePort: ReceivedNotificationPersistencePort
) : ListReceivedNotificationsUseCase {

    override suspend fun list(query: ReceivedNotificationQuery): ReceivedNotificationPage {
        // 다음 페이지가 있는지 알려고 하나 더 읽음
        val found = receivedNotificationPersistencePort.findReceived(query.recipientId, query.after, query.size + 1)
        val page = found.take(query.size)

        return ReceivedNotificationPage(
            notifications = page.map(ReceivedNotification::from),
            next = page.lastOrNull()
                ?.takeIf { found.size > query.size }
                ?.let { ReceivedNotificationCursor(it.requestedAt, it.id) }
        )
    }
}
