package me.rgunny.kachi.user.adapter.inbound.web

import jakarta.validation.Valid
import me.rgunny.kachi.user.adapter.inbound.web.dto.ExchangeLoginCodeRequest
import me.rgunny.kachi.user.adapter.inbound.web.dto.LogoutRequest
import me.rgunny.kachi.user.adapter.inbound.web.dto.RefreshTokenRequest
import me.rgunny.kachi.user.adapter.inbound.web.dto.TokenResponse
import me.rgunny.kachi.user.adapter.inbound.web.response.ApiResponse
import me.rgunny.kachi.user.application.port.inbound.auth.ExchangeLoginCodeUseCase
import me.rgunny.kachi.user.application.port.inbound.auth.model.ExchangeLoginCodeCommand
import me.rgunny.kachi.user.application.port.inbound.auth.model.LogoutCommand
import me.rgunny.kachi.user.application.port.inbound.auth.LogoutUseCase
import me.rgunny.kachi.user.application.port.inbound.auth.model.RefreshTokenCommand
import me.rgunny.kachi.user.application.port.inbound.auth.RefreshTokenUseCase
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

/**
 * 로그인 토큰 internal API.
 *
 * gateway가 브라우저 대신 토큰을 받고, 다시 발급받고, 폐기할 때 호출한다.
 */
@RestController
class InternalAuthController(
    private val exchangeLoginCodeUseCase: ExchangeLoginCodeUseCase,
    private val refreshTokenUseCase: RefreshTokenUseCase,
    private val logoutUseCase: LogoutUseCase
) {

    @PostMapping(ApiPaths.INTERNAL_LOGIN_CODE_EXCHANGE, version = ApiVersions.V1)
    fun exchange(
        @Valid @RequestBody request: ExchangeLoginCodeRequest
    ): ResponseEntity<ApiResponse<TokenResponse>> {
        val result = exchangeLoginCodeUseCase.exchange(ExchangeLoginCodeCommand(request.code, request.browserKey))

        return ResponseEntity.ok(ApiResponse.success(TokenResponse.from(result)))
    }

    @PostMapping(ApiPaths.INTERNAL_TOKEN_REFRESH, version = ApiVersions.V1)
    fun refresh(
        @Valid @RequestBody request: RefreshTokenRequest
    ): ResponseEntity<ApiResponse<TokenResponse>> {
        val result = refreshTokenUseCase.refresh(RefreshTokenCommand(request.refreshToken))

        return ResponseEntity.ok(ApiResponse.success(TokenResponse.from(result)))
    }

    @PostMapping(ApiPaths.INTERNAL_LOGOUT, version = ApiVersions.V1)
    fun logout(
        @Valid @RequestBody request: LogoutRequest
    ): ResponseEntity<ApiResponse<Unit>> {
        logoutUseCase.logout(LogoutCommand(request.refreshToken))

        return ResponseEntity.ok(ApiResponse.success())
    }
}
