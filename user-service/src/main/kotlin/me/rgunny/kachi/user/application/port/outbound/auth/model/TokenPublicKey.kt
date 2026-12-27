package me.rgunny.kachi.user.application.port.outbound.auth.model

import java.security.interfaces.RSAPublicKey

/**
 * 토큰의 서명을 확인하는 공개 키.
 */
data class TokenPublicKey(
    /** 토큰의 header가 가리키는 키의 이름(`kid`). */
    val id: String,
    val value: RSAPublicKey
)
