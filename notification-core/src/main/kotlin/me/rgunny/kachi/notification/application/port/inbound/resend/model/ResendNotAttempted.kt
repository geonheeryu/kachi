package me.rgunny.kachi.notification.application.port.inbound.resend.model

import me.rgunny.kachi.notification.domain.NotificationId

/**
 * 접수를 시도하지 않은 결과.
 */
data class ResendNotAttempted(
    override val originalId: NotificationId,
) : ResendOutcome
