package me.rgunny.kachi.notification.application.port.inbound.resend.model

import me.rgunny.kachi.notification.domain.NotificationId

/**
 * 새 알림으로 접수한 결과.
 */
data class ResendAccepted(
    override val originalId: NotificationId,
    val notificationId: NotificationId,
    val resendCount: Int,
) : ResendOutcome
