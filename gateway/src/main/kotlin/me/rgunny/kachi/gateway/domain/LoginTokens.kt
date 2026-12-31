package me.rgunny.kachi.gateway.domain

import java.time.Duration
import java.time.Instant

/**
 * 로그인한 사용자 대신 gateway가 보관하는 토큰.
 */
class LoginTokens(
    val accessToken: String,
    val accessTokenExpiresAt: Instant,
    val refreshToken: String
) {

    /** 서비스에 닿기 전에 access token이 끝날 수 있는지 답하는 함수. */
    fun needsRefresh(now: Instant): Boolean = !now.isBefore(accessTokenExpiresAt - EXPIRY_MARGIN)

    override fun toString(): String = "LoginTokens(****)"

    private companion object {

        /** 요청이 서비스에 닿을 때까지의 시간과 두 서버의 시계 차이. */
        val EXPIRY_MARGIN: Duration = Duration.ofSeconds(30)
    }
}
