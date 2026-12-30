package me.rgunny.kachi.gateway.domain

import java.time.Duration
import java.time.Instant

/**
 * 브라우저 하나의 로그인.
 */
class UserLogin private constructor(
    val tokens: LoginTokens,
    val loggedInAt: Instant
) {

    /** 쓰고 있어도 다시 로그인해야 하는 때가 됐는지 답하는 함수. */
    fun isExpired(now: Instant): Boolean = !now.isBefore(loggedInAt + MAX_DURATION)

    /** 로그인한 시각을 이어받아 토큰만 바꾼 로그인을 만드는 함수. */
    fun refreshed(tokens: LoginTokens): UserLogin = UserLogin(tokens, loggedInAt)

    companion object {

        /** NIST SP 800-63B-4 2.1.3절이 AAL1에 권하는 가장 긴 기간. */
        private val MAX_DURATION: Duration = Duration.ofDays(30)

        /** [now]에 토큰을 받아 시작한 로그인을 만드는 함수. */
        fun start(tokens: LoginTokens, now: Instant): UserLogin = UserLogin(tokens, loggedInAt = now)

        /** 저장된 로그인을 되돌리는 함수. */
        fun restore(tokens: LoginTokens, loggedInAt: Instant): UserLogin = UserLogin(tokens, loggedInAt)
    }
}
