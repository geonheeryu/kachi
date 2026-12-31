package me.rgunny.kachi.notification.service.adapter.inbound.web.admin.response

import me.rgunny.kachi.notification.application.port.inbound.resend.model.ResendNotificationsResult

/**
 * 여러 건 재발송 API 응답.
 */
data class ResendNotificationsResponse(
    val results: List<ResendOutcomeResponse>,
) {
    companion object {
        fun from(result: ResendNotificationsResult): ResendNotificationsResponse {
            return ResendNotificationsResponse(result.outcomes.map(ResendOutcomeResponse::from))
        }
    }
}
