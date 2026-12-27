package me.rgunny.kachi.user.adapter.outbound.auth

import java.security.KeyPairGenerator
import java.util.Base64
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import me.rgunny.kachi.user.support.TestRsaKeys
import me.rgunny.kachi.user.support.TestRsaKeys.privateKeyOf
import me.rgunny.kachi.user.support.TestRsaKeys.publicKeyOf
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("JwtKeySet")
class JwtKeySetTest {

    private val keyPair = TestRsaKeys.newKeyPair()

    @Test
    @DisplayName("개인 키에서 공개 키를 만들어 서명 키의 이름으로 제공한다")
    fun derivePublicKey() {
        val keys = JwtKeySet(privateKeyOf(keyPair))

        assertEquals(mapOf(keys.signingKeyId to keyPair.public), keys.publicKeys)
    }

    @Test
    @DisplayName("함께 제공할 공개 키를 그 키로 서명할 때와 같은 이름으로 제공한다")
    fun addPublicKeys() {
        val other = TestRsaKeys.newKeyPair()

        val keys = JwtKeySet(privateKeyOf(keyPair), listOf(publicKeyOf(other)))

        assertEquals(mapOf(keys.signingKeyId to keyPair.public, JwtKeySet(privateKeyOf(other)).signingKeyId to other.public), keys.publicKeys)
    }

    @Test
    @DisplayName("함께 제공할 공개 키가 셋이면 만들지 않는다")
    fun rejectThreePublicKeys() {
        val publicKeys = List(3) { publicKeyOf(TestRsaKeys.newKeyPair()) }

        assertFailsWith<IllegalArgumentException> { JwtKeySet(privateKeyOf(keyPair), publicKeys) }
    }

    @Test
    @DisplayName("2048비트보다 짧은 키를 거부한다")
    fun rejectShortKey() {
        val short = TestRsaKeys.newKeyPair(bits = 1024)

        assertFailsWith<IllegalArgumentException> { JwtKeySet(privateKeyOf(short)) }
        assertFailsWith<IllegalArgumentException> { JwtKeySet(privateKeyOf(keyPair), listOf(publicKeyOf(short))) }
    }

    @Test
    @DisplayName("RSA 개인 키가 아닌 값을 거부하고 예외에 그 값을 넣지 않는다")
    fun rejectOtherValues() {
        val ellipticCurveKey = Base64.getEncoder().encodeToString(KeyPairGenerator.getInstance("EC").generateKeyPair().private.encoded)

        listOf("", "not*base64", publicKeyOf(keyPair), ellipticCurveKey).forEach { value ->
            val exception = assertFailsWith<IllegalArgumentException>(value) { JwtKeySet(value) }

            assertFalse(value.isNotEmpty() && value in exception.stackTraceToString())
        }
    }
}
