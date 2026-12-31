package me.rgunny.kachi.notification.application.port.inbound.admin.model

import me.rgunny.kachi.notification.domain.NotificationId

/**
 * 앞 알림의 결과를 알 수 없어 시도하지 않은 결과.
 */
data class ResendNotAttempted(
    override val originalId: NotificationId,
) : ResendOutcome
