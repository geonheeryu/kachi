package me.rgunny.kachi.user.application.port.inbound.auth.model

import me.rgunny.kachi.user.application.token.TokenRole
import me.rgunny.kachi.user.domain.UserId

/** access token이 가리키는 사용자와 역할 */
data class AccessTokenAuthentication(
    val userId: UserId,
    val role: TokenRole
)
