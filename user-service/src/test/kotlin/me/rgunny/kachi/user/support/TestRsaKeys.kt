package me.rgunny.kachi.user.support

import java.security.KeyPair
import java.security.KeyPairGenerator
import java.util.Base64

/**
 * 테스트가 실행 중에 만드는 RSA 키.
 */
object TestRsaKeys {

    fun newKeyPair(bits: Int = 2048): KeyPair {
        return KeyPairGenerator.getInstance("RSA").apply { initialize(bits) }.generateKeyPair()
    }

    fun privateKeyOf(keyPair: KeyPair): String {
        return Base64.getEncoder().encodeToString(keyPair.private.encoded)
    }

    fun publicKeyOf(keyPair: KeyPair): String {
        return Base64.getEncoder().encodeToString(keyPair.public.encoded)
    }
}
