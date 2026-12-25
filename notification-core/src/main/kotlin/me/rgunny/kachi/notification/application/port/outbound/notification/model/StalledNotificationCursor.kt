package me.rgunny.kachi.notification.application.port.outbound.notification.model

import java.time.Instant
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationId

/**
 * 멈춘 알림 조회를 이어 갈 위치.
 */
data class StalledNotificationCursor(
    val lastTransitionAt: Instant,
    val notificationId: NotificationId,
) {
    companion object {

        fun after(notification: Notification): StalledNotificationCursor {
            return StalledNotificationCursor(
                lastTransitionAt = notification.lastTransitionAt,
                notificationId = notification.id,
            )
        }
    }
}
