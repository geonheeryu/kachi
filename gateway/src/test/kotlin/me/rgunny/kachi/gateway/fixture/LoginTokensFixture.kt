package me.rgunny.kachi.gateway.fixture

import java.time.Duration
import java.time.Instant
import me.rgunny.kachi.gateway.application.port.outbound.auth.model.LoginTokens

/**
 * 시험에 쓰는 토큰.
 */
object LoginTokensFixture {

    val NOW: Instant = Instant.parse("2026-12-30T00:00:00Z")
    val EXPIRES_AT: Instant = NOW.plus(Duration.ofMinutes(15))

    fun tokens(): LoginTokens = LoginTokens("access-1", EXPIRES_AT, "refresh-1")
}
