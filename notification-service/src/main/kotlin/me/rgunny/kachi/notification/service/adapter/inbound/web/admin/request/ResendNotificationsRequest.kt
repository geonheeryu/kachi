package me.rgunny.kachi.notification.service.adapter.inbound.web.admin.request

import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.Size
import me.rgunny.kachi.notification.application.port.inbound.resend.model.ResendNotificationsCommand

/**
 * 여러 건 재발송 요청 DTO.
 */
data class ResendNotificationsRequest(
    @field:Valid
    @field:NotEmpty(message = "targets는 필수입니다")
    @field:Size(max = 100, message = "targets는 100건 이하여야 합니다")
    val targets: List<ResendTargetRequest>?,

    @field:NotBlank(message = "reason은 필수입니다")
    @field:Size(max = 500, message = "reason은 500자 이하여야 합니다")
    val reason: String?,
) {
    fun toCommand(): ResendNotificationsCommand {
        return ResendNotificationsCommand(
            targets = requireNotNull(targets).map { it.toTarget() },
            reason = requireNotNull(reason),
        )
    }
}
