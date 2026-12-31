package me.rgunny.kachi.notification.service.adapter.inbound.web.admin.request

import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import me.rgunny.kachi.notification.application.port.inbound.dlt.model.DiscardNotificationDltMessageCommand
import me.rgunny.kachi.notification.domain.NotificationDltMessageId

/**
 * DLT 메시지 폐기 요청 DTO.
 */
data class DiscardNotificationDltMessageRequest(
    @field:NotBlank(message = "reason은 필수입니다")
    @field:Size(max = 500, message = "reason은 500자 이하여야 합니다")
    val reason: String?,
) {
    fun toCommand(messageId: NotificationDltMessageId): DiscardNotificationDltMessageCommand {
        return DiscardNotificationDltMessageCommand(messageId, requireNotNull(reason))
    }
}
