package me.rgunny.kachi.user.adapter.inbound.web

import jakarta.validation.Valid
import me.rgunny.kachi.user.adapter.inbound.web.dto.AdminLoginRequest
import me.rgunny.kachi.user.adapter.inbound.web.dto.AdminRefreshTokenRequest
import me.rgunny.kachi.user.adapter.inbound.web.dto.AdminTokenResponse
import me.rgunny.kachi.user.adapter.inbound.web.response.ApiResponse
import me.rgunny.kachi.user.application.port.inbound.admin.LoginAdminUseCase
import me.rgunny.kachi.user.application.port.inbound.admin.LogoutAdminUseCase
import me.rgunny.kachi.user.application.port.inbound.admin.RefreshAdminTokenUseCase
import me.rgunny.kachi.user.application.port.inbound.admin.model.LoginAdminCommand
import me.rgunny.kachi.user.application.port.inbound.admin.model.LogoutAdminCommand
import me.rgunny.kachi.user.application.port.inbound.admin.model.RefreshAdminTokenCommand
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

/**
 * 관리자의 로그인, 토큰 재발급, 로그아웃 internal API.
 *
 * 로그인 요청 수를 여기서 제한하지 않으므로 부르는 쪽이 제한해야 한다.
 */
@RestController
class InternalAdminAuthController(
    private val loginAdminUseCase: LoginAdminUseCase,
    private val refreshAdminTokenUseCase: RefreshAdminTokenUseCase,
    private val logoutAdminUseCase: LogoutAdminUseCase
) {

    @PostMapping(ApiPaths.INTERNAL_ADMIN_LOGIN, version = ApiVersions.V1)
    fun login(
        @Valid @RequestBody request: AdminLoginRequest
    ): ResponseEntity<ApiResponse<AdminTokenResponse>> {
        val result = loginAdminUseCase.login(LoginAdminCommand(request.loginId, request.password))

        return ResponseEntity.ok(ApiResponse.success(AdminTokenResponse.from(result)))
    }

    @PostMapping(ApiPaths.INTERNAL_ADMIN_TOKEN_REFRESH, version = ApiVersions.V1)
    fun refresh(
        @Valid @RequestBody request: AdminRefreshTokenRequest
    ): ResponseEntity<ApiResponse<AdminTokenResponse>> {
        val result = refreshAdminTokenUseCase.refresh(RefreshAdminTokenCommand(request.refreshToken))

        return ResponseEntity.ok(ApiResponse.success(AdminTokenResponse.from(result)))
    }

    @PostMapping(ApiPaths.INTERNAL_ADMIN_LOGOUT, version = ApiVersions.V1)
    fun logout(
        @Valid @RequestBody request: AdminRefreshTokenRequest
    ): ResponseEntity<ApiResponse<Unit>> {
        logoutAdminUseCase.logout(LogoutAdminCommand(request.refreshToken))

        return ResponseEntity.ok(ApiResponse.success())
    }
}
