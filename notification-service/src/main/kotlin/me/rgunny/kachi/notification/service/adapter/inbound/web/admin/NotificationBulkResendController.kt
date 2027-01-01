package me.rgunny.kachi.notification.service.adapter.inbound.web.admin

import jakarta.validation.Valid
import me.rgunny.kachi.notification.application.port.inbound.resend.ResendNotificationsUseCase
import me.rgunny.kachi.notification.service.adapter.inbound.web.ApiPaths
import me.rgunny.kachi.notification.service.adapter.inbound.web.ApiVersions
import me.rgunny.kachi.notification.service.adapter.inbound.web.admin.request.ResendNotificationsRequest
import me.rgunny.kachi.notification.service.adapter.inbound.web.admin.response.ResendNotificationsResponse
import me.rgunny.kachi.notification.service.adapter.inbound.web.response.ApiResponse
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

/**
 * 여러 건 재발송 API adapter.
 */
@RestController
class NotificationBulkResendController(
    private val resendNotificationsUseCase: ResendNotificationsUseCase,
) {

    /**
     * 고른 알림을 다시 보내고 알림마다의 결과를 응답하는 함수.
     */
    @PostMapping(ApiPaths.ADMIN_NOTIFICATIONS_RESEND, version = ApiVersions.V1)
    suspend fun resend(
        @AuthenticationPrincipal accessToken: Jwt,
        @Valid @RequestBody request: ResendNotificationsRequest,
    ): ApiResponse<ResendNotificationsResponse> {
        val result = resendNotificationsUseCase.resend(
            command = request.toCommand(),
            adminId = accessToken.adminId(),
        )

        return ApiResponse.success(ResendNotificationsResponse.from(result))
    }
}
