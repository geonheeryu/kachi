package me.rgunny.kachi.notification.application.port.outbound.outbox.model

import java.time.Instant
import me.rgunny.kachi.notification.domain.NotificationOutboxId

/**
 * 알림 outbox 검색에서 마지막으로 읽은 행의 위치.
 */
data class NotificationOutboxSearchCursor(
    val createdAt: Instant,
    val outboxId: NotificationOutboxId,
)
