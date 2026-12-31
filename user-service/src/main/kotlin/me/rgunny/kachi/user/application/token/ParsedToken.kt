package me.rgunny.kachi.user.application.token

import me.rgunny.kachi.user.domain.UserId

data class ParsedToken(
    val id: String,
    val userId: UserId,
    val type: TokenType,
    val role: TokenRole?
)
