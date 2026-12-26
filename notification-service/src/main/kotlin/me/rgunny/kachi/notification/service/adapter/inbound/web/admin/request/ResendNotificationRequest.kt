package me.rgunny.kachi.notification.service.adapter.inbound.web.admin.request

import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.PositiveOrZero
import jakarta.validation.constraints.Size
import me.rgunny.kachi.notification.application.port.inbound.admin.model.ResendNotificationCommand
import me.rgunny.kachi.notification.domain.NotificationId

/**
 * 운영자 재발송 요청 DTO.
 *
 * @property seenResendCount 운영자가 화면에서 본, 원래 알림을 다시 보낸 횟수(null이면 검증에서 거부).
 */
data class ResendNotificationRequest(
    @field:NotNull(message = "seenResendCount는 필수입니다")
    @field:PositiveOrZero(message = "seenResendCount는 0 이상이어야 합니다")
    val seenResendCount: Int?,

    @field:NotBlank(message = "reason은 필수입니다")
    @field:Size(max = 500, message = "reason은 500자 이하여야 합니다")
    val reason: String?,
) {
    fun toCommand(notificationId: NotificationId): ResendNotificationCommand {
        return ResendNotificationCommand(
            notificationId = notificationId,
            seenResendCount = requireNotNull(seenResendCount),
            reason = requireNotNull(reason),
        )
    }
}
