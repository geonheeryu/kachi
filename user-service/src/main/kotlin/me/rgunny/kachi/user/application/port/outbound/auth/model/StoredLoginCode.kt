package me.rgunny.kachi.user.application.port.outbound.auth.model

import me.rgunny.kachi.user.domain.UserId

/**
 * 로그인 코드에 묶어 저장하는 값.
 *
 * @property browserKeyHash 로그인한 브라우저의 쿠키에 있는 난수의 해시
 */
data class StoredLoginCode(
    val userId: UserId,
    val browserKeyHash: String
)
