package me.rgunny.kachi.notification.service.adapter.inbound.web.received

import me.rgunny.kachi.notification.application.port.inbound.received.ListReceivedNotificationsUseCase
import me.rgunny.kachi.notification.application.port.inbound.received.model.ReceivedNotificationQuery
import me.rgunny.kachi.notification.application.port.outbound.notification.model.ReceivedNotificationCursor
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.service.adapter.inbound.web.ApiPaths
import me.rgunny.kachi.notification.service.adapter.inbound.web.ApiVersions
import me.rgunny.kachi.notification.service.adapter.inbound.web.TimeCursor
import me.rgunny.kachi.notification.service.adapter.inbound.web.TimeCursorCodec
import me.rgunny.kachi.notification.service.adapter.inbound.web.received.response.ReceivedNotificationListResponse
import me.rgunny.kachi.notification.service.adapter.inbound.web.response.ApiResponse
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/**
 * 로그인한 사용자가 받은 알림 API adapter.
 */
@RestController
class ReceivedNotificationController(
    private val listReceivedNotificationsUseCase: ListReceivedNotificationsUseCase
) {

    /**
     * 로그인한 사용자가 받은 알림을 최근에 접수한 순으로 나눠 돌려주는 함수.
     */
    @GetMapping(ApiPaths.ME_NOTIFICATIONS, version = ApiVersions.V1)
    suspend fun list(
        @AuthenticationPrincipal accessToken: Jwt,
        @RequestParam(required = false) cursor: String?,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<ApiResponse<ReceivedNotificationListResponse>> {
        val page = listReceivedNotificationsUseCase.list(
            ReceivedNotificationQuery(
                recipientId = accessToken.subject,
                after = cursor?.let(TimeCursorCodec::decode)?.let { ReceivedNotificationCursor(it.at, NotificationId.of(it.id)) },
                size = size
            )
        )

        val nextCursor = page.next?.let { TimeCursorCodec.encode(TimeCursor(it.requestedAt, it.notificationId.id)) }

        return ResponseEntity.ok(ApiResponse.success(ReceivedNotificationListResponse.from(page, nextCursor)))
    }
}
