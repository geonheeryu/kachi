package me.rgunny.kachi.notification.service.adapter.inbound.web.received.response

import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.notification.application.port.inbound.received.model.ReceivedNotification
import me.rgunny.kachi.notification.domain.NotificationChannel

/**
 * 받은 알림 하나의 응답.
 */
data class ReceivedNotificationResponse(
    val notificationId: UUID,
    val channel: NotificationChannel,
    val keywords: List<String>,
    val message: String?,
    val requestedAt: Instant
) {
    companion object {
        fun from(notification: ReceivedNotification): ReceivedNotificationResponse {
            return ReceivedNotificationResponse(
                notificationId = notification.notificationId.id,
                channel = notification.channel,
                keywords = notification.keywords,
                message = notification.message,
                requestedAt = notification.requestedAt
            )
        }
    }
}
