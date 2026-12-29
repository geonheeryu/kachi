package me.rgunny.kachi.notification.application.port.outbound.notification.model

import java.time.Instant
import me.rgunny.kachi.notification.domain.NotificationId

/**
 * 받은 알림 목록에서 마지막으로 읽은 알림의 위치.
 */
data class ReceivedNotificationCursor(
    val requestedAt: Instant,
    val notificationId: NotificationId
)
