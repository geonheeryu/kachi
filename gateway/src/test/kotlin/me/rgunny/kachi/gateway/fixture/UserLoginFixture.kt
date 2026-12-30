package me.rgunny.kachi.gateway.fixture

import java.time.Duration
import java.time.Instant
import me.rgunny.kachi.gateway.domain.LoginTokens
import me.rgunny.kachi.gateway.domain.UserLogin

/**
 * 시험에 쓰는 로그인.
 */
object UserLoginFixture {

    val NOW: Instant = Instant.parse("2026-12-30T00:00:00Z")
    val EXPIRES_AT: Instant = NOW.plus(Duration.ofMinutes(15))

    fun login(): UserLogin = UserLogin(LoginTokens("access-1", EXPIRES_AT, "refresh-1"), loggedInAt = NOW)
}
