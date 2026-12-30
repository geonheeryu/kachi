package me.rgunny.kachi.notification.service.adapter.inbound.web.admin.request

import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.RecoverNotificationOutboxCommand
import me.rgunny.kachi.notification.domain.NotificationOutboxId

/**
 * 관리자의 outbox 복구 요청 DTO.
 */
data class RecoverNotificationOutboxRequest(
    @field:NotBlank(message = "reason은 필수입니다")
    @field:Size(max = 500, message = "reason은 500자 이하여야 합니다")
    val reason: String?,
) {
    fun toCommand(outboxId: NotificationOutboxId): RecoverNotificationOutboxCommand {
        return RecoverNotificationOutboxCommand(outboxId, requireNotNull(reason))
    }
}
