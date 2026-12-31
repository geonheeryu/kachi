package me.rgunny.kachi.user.adapter.outbound.auth

import me.rgunny.kachi.user.application.token.TokenRole
import me.rgunny.kachi.user.domain.UserId
import java.time.Instant

data class JwtTokenClaims(
    val id: String,
    val userId: UserId,
    val type: JwtTokenType,
    val role: TokenRole?,
    val expiresAt: Instant
)
