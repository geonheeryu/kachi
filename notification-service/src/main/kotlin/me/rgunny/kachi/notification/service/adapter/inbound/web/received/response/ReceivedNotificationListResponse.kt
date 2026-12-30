package me.rgunny.kachi.notification.service.adapter.inbound.web.received.response

import me.rgunny.kachi.notification.application.port.inbound.received.model.ReceivedNotificationPage
import me.rgunny.kachi.notification.service.adapter.inbound.web.received.ReceivedNotificationCursorCodec

/**
 * 받은 알림 한 페이지의 응답.
 *
 * @property nextCursor 다음 페이지를 요청할 때 `cursor`에 넣는 값(마지막 페이지면 null).
 */
data class ReceivedNotificationListResponse(
    val notifications: List<ReceivedNotificationResponse>,
    val nextCursor: String?
) {
    companion object {
        fun from(page: ReceivedNotificationPage): ReceivedNotificationListResponse {
            return ReceivedNotificationListResponse(
                notifications = page.notifications.map(ReceivedNotificationResponse::from),
                nextCursor = page.next?.let(ReceivedNotificationCursorCodec::encode)
            )
        }
    }
}
