package me.rgunny.kachi.user.adapter.outbound.auth

import me.rgunny.kachi.user.application.port.outbound.auth.TokenPublicKeyPort
import me.rgunny.kachi.user.application.port.outbound.auth.model.TokenPublicKey

/**
 * 설정에서 읽은 JWT 키의 공개 키를 돌려주는 출력 어댑터.
 */
class TokenPublicKeyJwtAdapter(
    private val keys: JwtKeySet
) : TokenPublicKeyPort {

    override fun findAll(): List<TokenPublicKey> = keys.publicKeys.map { (id, key) -> TokenPublicKey(id, key) }
}
