package me.rgunny.kachi.notification.service.adapter.inbound.web.admin.response

import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.notification.application.port.inbound.operation.model.NotificationOperationSummary

/**
 * 조작 기록 하나의 응답.
 */
data class NotificationOperationResponse(
    val operationId: UUID,
    val type: String,
    val targetId: UUID,
    val adminId: UUID,
    val reason: String,
    val fromStatus: String,
    val toStatus: String,
    val createdNotificationId: UUID?,
    val operatedAt: Instant,
) {
    companion object {
        fun from(operation: NotificationOperationSummary): NotificationOperationResponse {
            return NotificationOperationResponse(
                operationId = operation.operationId.id,
                type = operation.type.name,
                targetId = operation.targetId,
                adminId = operation.adminId,
                reason = operation.reason,
                fromStatus = operation.fromStatus,
                toStatus = operation.toStatus,
                createdNotificationId = operation.createdNotificationId?.id,
                operatedAt = operation.operatedAt,
            )
        }
    }
}
