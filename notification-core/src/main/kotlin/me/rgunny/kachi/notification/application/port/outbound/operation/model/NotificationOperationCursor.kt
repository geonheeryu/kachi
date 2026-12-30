package me.rgunny.kachi.notification.application.port.outbound.operation.model

import java.time.Instant
import me.rgunny.kachi.notification.domain.NotificationOperationId

/**
 * 조작 기록 목록에서 마지막으로 읽은 기록의 위치.
 */
data class NotificationOperationCursor(
    val operatedAt: Instant,
    val operationId: NotificationOperationId,
)
