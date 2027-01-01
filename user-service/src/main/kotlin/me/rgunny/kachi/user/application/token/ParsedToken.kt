package me.rgunny.kachi.user.application.token

import me.rgunny.kachi.user.domain.UserId
import java.time.Instant

data class ParsedToken(
    val id: String,
    val userId: UserId,
    val type: TokenType,
    val role: TokenRole?,
    val expiresAt: Instant
)
