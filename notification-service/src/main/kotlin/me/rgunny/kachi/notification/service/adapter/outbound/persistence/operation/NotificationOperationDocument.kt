package me.rgunny.kachi.notification.service.adapter.outbound.persistence.operation

import java.time.Instant
import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.index.CompoundIndex
import org.springframework.data.mongodb.core.index.CompoundIndexes
import org.springframework.data.mongodb.core.mapping.Document

/**
 * 관리자의 조작 기록 document.
 */
@Document("notification_operations")
@CompoundIndexes(
    CompoundIndex(
        name = "idx_notification_operations_operated_at",
        def = "{'operatedAt': -1, '_id': -1}"
    ),
    CompoundIndex(
        name = "idx_notification_operations_type_operated_at",
        def = "{'type': 1, 'operatedAt': -1, '_id': -1}"
    )
)
data class NotificationOperationDocument(
    @Id
    val id: String,
    val type: String,
    val targetId: String,
    val adminId: String,
    val reason: String,
    val fromStatus: String,
    val toStatus: String,
    val createdNotificationId: String?,
    val operatedAt: Instant,
)
