package me.rgunny.kachi.notification.service.adapter.inbound.web.admin.request

import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.PositiveOrZero
import java.util.UUID
import me.rgunny.kachi.notification.application.port.inbound.resend.model.ResendTarget
import me.rgunny.kachi.notification.domain.NotificationId

/**
 * 여러 건 재발송 요청에서 고른 알림 하나.
 */
data class ResendTargetRequest(
    @field:NotNull(message = "notificationId는 필수입니다")
    val notificationId: UUID?,

    @field:NotNull(message = "seenResendCount는 필수입니다")
    @field:PositiveOrZero(message = "seenResendCount는 0 이상이어야 합니다")
    val seenResendCount: Int?,
) {
    fun toTarget(): ResendTarget {
        return ResendTarget(
            notificationId = NotificationId.of(requireNotNull(notificationId)),
            seenResendCount = requireNotNull(seenResendCount),
        )
    }
}
