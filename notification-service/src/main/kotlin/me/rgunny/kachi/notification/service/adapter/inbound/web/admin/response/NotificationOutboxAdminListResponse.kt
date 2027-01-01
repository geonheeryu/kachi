package me.rgunny.kachi.notification.service.adapter.inbound.web.admin.response

import me.rgunny.kachi.notification.application.port.inbound.outbox.model.NotificationOutboxSummary

/**
 * 관리자가 찾은 outbox 한 페이지의 응답.
 *
 * @property nextCursor 다음 페이지를 요청할 때 `cursor`에 넣는 값(마지막 페이지면 null).
 */
data class NotificationOutboxAdminListResponse(
    val outboxes: List<NotificationOutboxAdminResponse>,
    val nextCursor: String?,
) {
    companion object {
        fun from(outboxes: List<NotificationOutboxSummary>, nextCursor: String?): NotificationOutboxAdminListResponse {
            return NotificationOutboxAdminListResponse(
                outboxes = outboxes.map(NotificationOutboxAdminResponse::from),
                nextCursor = nextCursor,
            )
        }
    }
}
