package me.rgunny.kachi.gateway.adapter.inbound.web.session

import java.time.Instant
import me.rgunny.kachi.gateway.application.port.outbound.auth.model.LoginTokens

/**
 * 토큰과 세션 속성 문자열 사이의 codec.
 *
 * JWT와 refresh token에는 줄바꿈이 없다.
 */
object LoginTokensCodec {

    /** 토큰을 담는 세션 속성의 이름. */
    const val ATTRIBUTE = "loginTokens"

    fun encode(tokens: LoginTokens): String {
        return listOf(tokens.accessToken, tokens.accessTokenExpiresAt, tokens.refreshToken).joinToString("\n")
    }

    fun decode(value: String): LoginTokens {
        val (accessToken, accessTokenExpiresAt, refreshToken) = value.split("\n")

        return LoginTokens(accessToken, Instant.parse(accessTokenExpiresAt), refreshToken)
    }
}
