package me.rgunny.kachi.notification.application.port.inbound.resend.model

import me.rgunny.kachi.notification.domain.NotificationId

/**
 * 접수됐는지 알 수 없는 결과.
 */
data class ResendOutcomeUnknown(
    override val originalId: NotificationId,
) : ResendOutcome
