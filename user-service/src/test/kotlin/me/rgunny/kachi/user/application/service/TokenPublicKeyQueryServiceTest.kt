package me.rgunny.kachi.user.application.service

import me.rgunny.kachi.user.application.port.outbound.auth.TokenPublicKeyPort
import me.rgunny.kachi.user.application.port.outbound.auth.model.TokenPublicKey
import me.rgunny.kachi.user.support.TestRsaKeys
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.security.interfaces.RSAPublicKey
import kotlin.test.assertEquals

@DisplayName("TokenPublicKeyQueryService")
class TokenPublicKeyQueryServiceTest {

    @Test
    @DisplayName("서명 키와 함께 쓸 키의 공개 키를 모두 돌려준다")
    fun listTokenPublicKeys() {
        val keys = listOf(publicKey("signing"), publicKey("additional"))
        val service = TokenPublicKeyQueryService(object : TokenPublicKeyPort {
            override fun findAll(): List<TokenPublicKey> = keys
        })

        assertEquals(keys, service.listTokenPublicKeys())
    }

    private fun publicKey(id: String) = TokenPublicKey(id, TestRsaKeys.newKeyPair().public as RSAPublicKey)
}
