package me.rgunny.kachi.notification.application.port.inbound.resend.model

import me.rgunny.kachi.notification.domain.NotificationId

/**
 * 다른 재발송이 먼저 접수돼 접수하지 않은 결과.
 */
data class ResendCountMismatched(
    override val originalId: NotificationId,
    val currentResendCount: Int,
) : ResendOutcome
