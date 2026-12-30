package me.rgunny.kachi.gateway.adapter.outbound.auth.dto

import java.time.Instant
import me.rgunny.kachi.gateway.application.port.outbound.auth.model.LoginTokens

/**
 * 인증 API가 발급한 토큰.
 *
 * data class면 toString에 토큰이 드러난다.
 */
class AuthTokenData(
    val accessToken: String,
    val accessTokenExpiresAt: Instant,
    val refreshToken: String
) {

    fun toLoginTokens(): LoginTokens {
        return LoginTokens(accessToken, accessTokenExpiresAt, refreshToken)
    }
}
