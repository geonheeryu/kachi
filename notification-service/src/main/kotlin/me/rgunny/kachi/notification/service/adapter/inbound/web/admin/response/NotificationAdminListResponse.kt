package me.rgunny.kachi.notification.service.adapter.inbound.web.admin.response

import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationSummary

/**
 * 관리자가 찾은 알림 한 페이지의 응답.
 *
 * @property nextCursor 다음 페이지를 요청할 때 `cursor`에 넣는 값(마지막 페이지면 null).
 */
data class NotificationAdminListResponse(
    val notifications: List<NotificationAdminResponse>,
    val nextCursor: String?,
) {
    companion object {
        fun from(notifications: List<NotificationSummary>, nextCursor: String?): NotificationAdminListResponse {
            return NotificationAdminListResponse(
                notifications = notifications.map(NotificationAdminResponse::from),
                nextCursor = nextCursor,
            )
        }
    }
}
