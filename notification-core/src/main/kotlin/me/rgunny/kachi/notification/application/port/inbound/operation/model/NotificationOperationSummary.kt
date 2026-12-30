package me.rgunny.kachi.notification.application.port.inbound.operation.model

import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.NotificationOperation
import me.rgunny.kachi.notification.domain.NotificationOperationId
import me.rgunny.kachi.notification.domain.NotificationOperationType

/**
 * 운영 API에 노출할 조작 기록 snapshot.
 */
data class NotificationOperationSummary(
    val operationId: NotificationOperationId,
    val type: NotificationOperationType,
    val targetId: UUID,
    val adminId: UUID,
    val reason: String,
    val fromStatus: String,
    val toStatus: String,
    val createdNotificationId: NotificationId?,
    val operatedAt: Instant,
) {
    companion object {
        fun from(operation: NotificationOperation): NotificationOperationSummary {
            return NotificationOperationSummary(
                operationId = operation.id,
                type = operation.type,
                targetId = operation.targetId,
                adminId = operation.adminId,
                reason = operation.reason,
                fromStatus = operation.fromStatus,
                toStatus = operation.toStatus,
                createdNotificationId = operation.createdNotificationId,
                operatedAt = operation.operatedAt,
            )
        }
    }
}
