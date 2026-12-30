package me.rgunny.kachi.gateway.fixture

import java.time.Instant
import me.rgunny.kachi.gateway.domain.LoginTokens

/**
 * 시험에 쓰는 토큰.
 */
object LoginTokensFixture {

    val EXPIRES_AT: Instant = Instant.parse("2026-12-30T06:00:00Z")

    fun tokens(): LoginTokens = LoginTokens("access-1", EXPIRES_AT, "refresh-1")
}
