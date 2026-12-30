package me.rgunny.kachi.user.adapter.inbound.web.security

import me.rgunny.kachi.user.application.token.TokenRole
import me.rgunny.kachi.user.domain.UserId

data class AuthenticatedUser(
    val userId: UserId,
    val role: TokenRole
)
