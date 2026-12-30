package me.rgunny.kachi.user.adapter.inbound.web

import jakarta.validation.Valid
import me.rgunny.kachi.user.adapter.inbound.web.dto.AccessTokenResponse
import me.rgunny.kachi.user.adapter.inbound.web.dto.AdminLoginRequest
import me.rgunny.kachi.user.adapter.inbound.web.response.ApiResponse
import me.rgunny.kachi.user.application.port.inbound.admin.LoginAdminUseCase
import me.rgunny.kachi.user.application.port.inbound.admin.model.LoginAdminCommand
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

/**
 * 관리자 로그인 internal API.
 *
 * 로그인 요청 수를 여기서 제한하지 않으므로 부르는 쪽이 제한해야 한다.
 */
@RestController
class InternalAdminAuthController(
    private val loginAdminUseCase: LoginAdminUseCase
) {

    @PostMapping(ApiPaths.INTERNAL_ADMIN_LOGIN, version = ApiVersions.V1)
    fun login(
        @Valid @RequestBody request: AdminLoginRequest
    ): ResponseEntity<ApiResponse<AccessTokenResponse>> {
        val result = loginAdminUseCase.login(LoginAdminCommand(request.loginId, request.password))

        return ResponseEntity.ok(ApiResponse.success(AccessTokenResponse.from(result)))
    }
}
