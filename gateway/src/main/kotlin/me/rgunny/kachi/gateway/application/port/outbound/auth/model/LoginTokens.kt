package me.rgunny.kachi.gateway.application.port.outbound.auth.model

import java.time.Instant

/**
 * 로그인한 사용자 대신 gateway가 보관하는 토큰.
 */
class LoginTokens(
    val accessToken: String,
    val accessTokenExpiresAt: Instant,
    val refreshToken: String
) {

    override fun toString(): String = "LoginTokens(****)"
}
