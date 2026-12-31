package me.rgunny.kachi.notification.service.adapter.inbound.web.admin.response

import me.rgunny.kachi.notification.application.port.inbound.operation.model.NotificationOperationPage

/**
 * 조작 기록 한 페이지의 응답.
 *
 * @property nextCursor 다음 페이지를 요청할 때 `cursor`에 넣는 값(마지막 페이지면 null).
 */
data class NotificationOperationListResponse(
    val operations: List<NotificationOperationResponse>,
    val nextCursor: String?,
) {
    companion object {
        fun from(page: NotificationOperationPage, nextCursor: String?): NotificationOperationListResponse {
            return NotificationOperationListResponse(
                operations = page.operations.map(NotificationOperationResponse::from),
                nextCursor = nextCursor,
            )
        }
    }
}
