package me.rgunny.kachi.notification.application.port.inbound.outbox.model

import me.rgunny.kachi.notification.domain.NotificationOutboxId

/**
 * 관리자의 outbox 복구 요청.
 *
 * @property reason 조작 기록과 알림의 상태 이력에 남는 사유.
 */
data class RecoverNotificationOutboxCommand(
    val outboxId: NotificationOutboxId,
    val reason: String,
)
