package me.rgunny.kachi.notification.service.adapter.inbound.web.admin.response

import me.rgunny.kachi.notification.application.port.inbound.dlt.model.NotificationDltMessageSummary

/**
 * 관리자가 찾은 DLT 메시지 한 페이지의 응답.
 *
 * @property nextCursor 다음 페이지를 요청할 때 `cursor`에 넣는 값(마지막 페이지면 null).
 */
data class NotificationDltMessageAdminListResponse(
    val messages: List<NotificationDltMessageAdminResponse>,
    val nextCursor: String?,
) {
    companion object {
        fun from(messages: List<NotificationDltMessageSummary>, nextCursor: String?): NotificationDltMessageAdminListResponse {
            return NotificationDltMessageAdminListResponse(
                messages = messages.map(NotificationDltMessageAdminResponse::from),
                nextCursor = nextCursor,
            )
        }
    }
}
