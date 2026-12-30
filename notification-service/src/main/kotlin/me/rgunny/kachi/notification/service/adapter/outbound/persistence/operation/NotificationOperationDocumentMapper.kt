package me.rgunny.kachi.notification.service.adapter.outbound.persistence.operation

import java.util.UUID
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.NotificationOperation
import me.rgunny.kachi.notification.domain.NotificationOperationId
import me.rgunny.kachi.notification.domain.NotificationOperationType
import org.springframework.stereotype.Component

/**
 * 조작 기록의 domain/document 변환.
 */
@Component
class NotificationOperationDocumentMapper {

    fun toDocument(operation: NotificationOperation): NotificationOperationDocument {
        return NotificationOperationDocument(
            id = operation.id.id.toString(),
            type = operation.type.name,
            targetId = operation.targetId.toString(),
            adminId = operation.adminId.toString(),
            reason = operation.reason,
            fromStatus = operation.fromStatus,
            toStatus = operation.toStatus,
            createdNotificationId = operation.createdNotificationId?.id?.toString(),
            operatedAt = operation.operatedAt,
        )
    }

    fun toDomain(document: NotificationOperationDocument): NotificationOperation {
        return NotificationOperation.restore(
            id = NotificationOperationId.of(UUID.fromString(document.id)),
            type = NotificationOperationType.valueOf(document.type),
            targetId = UUID.fromString(document.targetId),
            adminId = UUID.fromString(document.adminId),
            reason = document.reason,
            fromStatus = document.fromStatus,
            toStatus = document.toStatus,
            createdNotificationId = document.createdNotificationId?.let { NotificationId.of(UUID.fromString(it)) },
            operatedAt = document.operatedAt,
        )
    }
}
