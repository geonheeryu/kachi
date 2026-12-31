package me.rgunny.kachi.notification.application.port.inbound.resend.model

import me.rgunny.kachi.notification.domain.NotificationId

/**
 * 고른 알림이 없어 접수하지 않은 결과.
 */
data class ResendTargetNotFound(
    override val originalId: NotificationId,
) : ResendOutcome
