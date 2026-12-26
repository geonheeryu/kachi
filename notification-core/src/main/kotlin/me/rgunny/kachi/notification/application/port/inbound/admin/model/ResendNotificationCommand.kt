package me.rgunny.kachi.notification.application.port.inbound.admin.model

import me.rgunny.kachi.notification.domain.NotificationId

/**
 * 운영자의 재발송 요청.
 *
 * @property notificationId 다시 보낼 원래 알림의 식별자.
 * @property seenResendCount 운영자가 화면에서 본, 원래 알림을 다시 보낸 횟수.
 * @property reason 운영자가 적은 사유.
 */
data class ResendNotificationCommand(
    val notificationId: NotificationId,
    val seenResendCount: Int,
    val reason: String,
)
