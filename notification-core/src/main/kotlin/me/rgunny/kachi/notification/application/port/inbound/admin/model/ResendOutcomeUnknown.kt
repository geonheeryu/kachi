package me.rgunny.kachi.notification.application.port.inbound.admin.model

import me.rgunny.kachi.notification.domain.NotificationId

/**
 * 저장소의 예외로 접수됐는지 알 수 없는 결과.
 */
data class ResendOutcomeUnknown(
    override val originalId: NotificationId,
) : ResendOutcome
