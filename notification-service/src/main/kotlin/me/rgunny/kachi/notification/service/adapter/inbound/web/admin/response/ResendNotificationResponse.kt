package me.rgunny.kachi.notification.service.adapter.inbound.web.admin.response

import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.notification.application.port.inbound.admin.model.ResendNotificationResult

/**
 * 운영자 재발송 API 응답.
 */
data class ResendNotificationResponse(
    val notificationId: UUID,
    val originalId: UUID,
    val resendCount: Int,
    val requestedAt: Instant,
) {
    companion object {
        fun from(result: ResendNotificationResult): ResendNotificationResponse {
            return ResendNotificationResponse(
                notificationId = result.notificationId.id,
                originalId = result.originalId.id,
                resendCount = result.resendCount,
                requestedAt = result.requestedAt,
            )
        }
    }
}
