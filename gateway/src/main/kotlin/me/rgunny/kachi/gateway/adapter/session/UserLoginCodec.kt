package me.rgunny.kachi.gateway.adapter.session

import java.time.Instant
import me.rgunny.kachi.gateway.domain.LoginTokens
import me.rgunny.kachi.gateway.domain.UserLogin

/**
 * 로그인과 세션 속성 문자열 사이의 codec.
 *
 * JWT와 refresh token에는 줄바꿈이 없다.
 */
object UserLoginCodec {

    /** 로그인을 담는 세션 속성의 이름. */
    const val ATTRIBUTE = "userLogin"

    fun encode(login: UserLogin): String {
        val tokens = login.tokens

        return listOf(tokens.accessToken, tokens.accessTokenExpiresAt, tokens.refreshToken, login.loggedInAt).joinToString("\n")
    }

    fun decode(value: String): UserLogin {
        val (accessToken, accessTokenExpiresAt, refreshToken, loggedInAt) = value.split("\n")

        return UserLogin.restore(
            tokens = LoginTokens(accessToken, Instant.parse(accessTokenExpiresAt), refreshToken),
            loggedInAt = Instant.parse(loggedInAt)
        )
    }
}
