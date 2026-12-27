package me.rgunny.kachi.user.application.service

import me.rgunny.kachi.user.application.port.inbound.auth.ListTokenPublicKeysUseCase
import me.rgunny.kachi.user.application.port.outbound.auth.TokenPublicKeyPort
import me.rgunny.kachi.user.application.port.outbound.auth.model.TokenPublicKey
import org.springframework.stereotype.Service

/**
 * 토큰의 서명을 확인할 공개 키를 조회하는 서비스.
 */
@Service
class TokenPublicKeyQueryService(
    private val tokenPublicKeyPort: TokenPublicKeyPort
) : ListTokenPublicKeysUseCase {

    override fun listTokenPublicKeys(): List<TokenPublicKey> = tokenPublicKeyPort.findAll()
}
