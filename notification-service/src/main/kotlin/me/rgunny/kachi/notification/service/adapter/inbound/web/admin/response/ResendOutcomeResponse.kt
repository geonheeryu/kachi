package me.rgunny.kachi.notification.service.adapter.inbound.web.admin.response

import java.util.UUID
import me.rgunny.kachi.notification.application.port.inbound.resend.model.ResendAccepted
import me.rgunny.kachi.notification.application.port.inbound.resend.model.ResendCountMismatched
import me.rgunny.kachi.notification.application.port.inbound.resend.model.ResendNotAttempted
import me.rgunny.kachi.notification.application.port.inbound.resend.model.ResendOutcome
import me.rgunny.kachi.notification.application.port.inbound.resend.model.ResendOutcomeUnknown
import me.rgunny.kachi.notification.application.port.inbound.resend.model.ResendTargetNotFound

/**
 * 고른 알림 하나를 다시 보낸 결과의 응답.
 *
 * @property notificationId 새로 접수한 알림의 식별자(접수하지 않았으면 null).
 * @property resendCount 고른 알림에 저장된 다시 보낸 횟수(접수나 횟수 불일치가 아니면 null).
 */
data class ResendOutcomeResponse(
    val originalId: UUID,
    val outcome: ResendOutcomeType,
    val notificationId: UUID? = null,
    val resendCount: Int? = null,
) {
    companion object {
        fun from(outcome: ResendOutcome): ResendOutcomeResponse {
            val originalId = outcome.originalId.id

            return when (outcome) {
                is ResendAccepted -> ResendOutcomeResponse(
                    originalId = originalId,
                    outcome = ResendOutcomeType.ACCEPTED,
                    notificationId = outcome.notificationId.id,
                    resendCount = outcome.resendCount,
                )
                is ResendTargetNotFound -> ResendOutcomeResponse(originalId, ResendOutcomeType.NOT_FOUND)
                is ResendCountMismatched -> ResendOutcomeResponse(
                    originalId = originalId,
                    outcome = ResendOutcomeType.COUNT_MISMATCH,
                    resendCount = outcome.currentResendCount,
                )
                is ResendOutcomeUnknown -> ResendOutcomeResponse(originalId, ResendOutcomeType.UNKNOWN)
                is ResendNotAttempted -> ResendOutcomeResponse(originalId, ResendOutcomeType.NOT_ATTEMPTED)
            }
        }
    }
}
