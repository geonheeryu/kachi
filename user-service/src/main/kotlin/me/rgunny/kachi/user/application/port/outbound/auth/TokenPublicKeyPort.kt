package me.rgunny.kachi.user.application.port.outbound.auth

import me.rgunny.kachi.user.application.port.outbound.auth.model.TokenPublicKey

/**
 * 토큰의 서명을 확인할 공개 키를 읽는 출력 포트.
 */
interface TokenPublicKeyPort {

    /** 지금 쓰는 서명 키의 공개 키와 키를 바꾸는 동안 함께 쓸 공개 키를 모두 읽는 함수. */
    fun findAll(): List<TokenPublicKey>
}
