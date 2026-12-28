package me.rgunny.kachi.notification.application.port.inbound.received.model

import java.time.Instant
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.domain.NotificationId

/**
 * 사용자에게 보이는 받은 알림 하나.
 */
data class ReceivedNotification(
    val notificationId: NotificationId,
    val channel: NotificationChannel,
    val keywords: List<String>,
    val message: String?,
    val requestedAt: Instant
) {

    companion object {

        fun from(notification: Notification): ReceivedNotification {
            return ReceivedNotification(
                notificationId = notification.id,
                channel = notification.channel,
                keywords = notification.origin.keywords,
                message = notification.message,
                requestedAt = notification.requestedAt
            )
        }
    }
}
