package me.rgunny.kachi.notification.application.port.inbound.resend.model

import me.rgunny.kachi.notification.domain.NotificationId

/**
 * 관리자가 다시 보내려고 고른 알림 하나.
 */
data class ResendTarget(
    val notificationId: NotificationId,
    val seenResendCount: Int,
)
