package me.rgunny.kachi.notification.service.adapter.inbound.web.admin

import jakarta.validation.Valid
import java.util.UUID
import me.rgunny.kachi.notification.application.port.inbound.admin.ResendNotificationUseCase
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.service.adapter.inbound.web.ApiPaths
import me.rgunny.kachi.notification.service.adapter.inbound.web.ApiVersions
import me.rgunny.kachi.notification.service.adapter.inbound.web.admin.request.ResendNotificationRequest
import me.rgunny.kachi.notification.service.adapter.inbound.web.admin.response.ResendNotificationResponse
import me.rgunny.kachi.notification.service.adapter.inbound.web.response.ApiResponse
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

/**
 * 운영자 재발송 API adapter.
 */
@RestController
class NotificationResendController(
    private val resendNotificationUseCase: ResendNotificationUseCase,
) {

    /**
     * 원래 알림과 같은 내용의 새 알림을 접수하는 함수.
     */
    @PostMapping(ApiPaths.ADMIN_NOTIFICATION_RESEND, version = ApiVersions.V1)
    suspend fun resend(
        @AuthenticationPrincipal accessToken: Jwt,
        @PathVariable notificationId: UUID,
        @Valid @RequestBody request: ResendNotificationRequest,
    ): ResponseEntity<ApiResponse<ResendNotificationResponse>> {
        val result = resendNotificationUseCase.resend(
            command = request.toCommand(NotificationId.of(notificationId)),
            adminId = accessToken.adminId(),
        )

        return ResponseEntity
            .status(HttpStatus.ACCEPTED)
            .body(ApiResponse.success(ResendNotificationResponse.from(result)))
    }
}
