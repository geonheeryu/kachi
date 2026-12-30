package me.rgunny.kachi.user.application.port.outbound.auth.model

import me.rgunny.kachi.user.domain.UserId

/**
 * 로그인 코드에 묶어 저장하는 값.
 */
data class StoredLoginCode(
    val userId: UserId,
    val browserKeyHash: String
)
