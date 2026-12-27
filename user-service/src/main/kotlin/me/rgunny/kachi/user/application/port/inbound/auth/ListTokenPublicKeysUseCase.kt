package me.rgunny.kachi.user.application.port.inbound.auth

import me.rgunny.kachi.user.application.port.outbound.auth.model.TokenPublicKey

/**
 * 토큰을 검증하는 서비스에 줄 공개 키를 조회하는 유스케이스.
 */
interface ListTokenPublicKeysUseCase {

    fun listTokenPublicKeys(): List<TokenPublicKey>
}
