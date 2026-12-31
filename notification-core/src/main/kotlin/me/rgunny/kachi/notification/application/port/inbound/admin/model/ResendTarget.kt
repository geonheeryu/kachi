package me.rgunny.kachi.notification.application.port.inbound.admin.model

import me.rgunny.kachi.notification.domain.NotificationId

/**
 * 관리자가 다시 보내려고 고른 알림 하나.
 *
 * @property seenResendCount 관리자가 화면에서 본, 이 알림을 다시 보낸 횟수.
 */
data class ResendTarget(
    val notificationId: NotificationId,
    val seenResendCount: Int,
)
