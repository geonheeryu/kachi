package me.rgunny.kachi.user.adapter.outbound.auth

import io.jsonwebtoken.security.Jwks
import me.rgunny.kachi.user.application.port.outbound.auth.TokenPublicKeyPort
import me.rgunny.kachi.user.application.token.TokenPublicKey
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.interfaces.RSAKey
import java.security.interfaces.RSAPrivateCrtKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAPublicKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * 토큰을 서명하는 RSA 개인 키와 서명을 확인하는 공개 키의 묶음.
 */
class JwtKeySet(
    base64PrivateKey: String,
    base64AdditionalPublicKeys: List<String> = emptyList()
) : TokenPublicKeyPort {

    val signingKey: RSAPrivateCrtKey

    /** 서명 키의 이름(공개 키의 RFC 7638 thumbprint). */
    val signingKeyId: String

    /** 키의 이름에서 공개 키를 찾는 표. */
    val publicKeys: Map<String, RSAPublicKey>

    init {
        require(base64AdditionalPublicKeys.size <= MAX_ADDITIONAL_PUBLIC_KEYS) { "함께 쓸 공개 키는 ${MAX_ADDITIONAL_PUBLIC_KEYS}개까지입니다" }

        signingKey = parse(base64PrivateKey, "개인 키") { rsa.generatePrivate(PKCS8EncodedKeySpec(it)) as RSAPrivateCrtKey }

        val signingPublicKey = rsa.generatePublic(RSAPublicKeySpec(signingKey.modulus, signingKey.publicExponent)) as RSAPublicKey
        val additionalPublicKeys = base64AdditionalPublicKeys.map { value ->
            parse(value, "공개 키") { rsa.generatePublic(X509EncodedKeySpec(it)) as RSAPublicKey }
        }

        signingKeyId = keyId(signingPublicKey)
        publicKeys = (additionalPublicKeys + signingPublicKey).associateBy(::keyId)
    }

    override fun findAll(): List<TokenPublicKey> = publicKeys.map { (id, key) -> TokenPublicKey(id, key) }

    companion object {
        private const val MIN_KEY_BITS = 2048
        private const val MAX_ADDITIONAL_PUBLIC_KEYS = 2
        private val rsa = KeyFactory.getInstance("RSA")

        private fun <T : RSAKey> parse(base64Key: String, name: String, read: (ByteArray) -> T): T {
            val key = try {
                read(Base64.getDecoder().decode(base64Key))
            } catch (exception: IllegalArgumentException) {
                throw IllegalArgumentException("$name 값은 base64 문자열이어야 합니다", exception)
            } catch (exception: GeneralSecurityException) {
                throw IllegalArgumentException("$name 값은 RSA 키여야 합니다", exception)
            }

            require(key.modulus.bitLength() >= MIN_KEY_BITS) { "${name}는 ${MIN_KEY_BITS}비트 이상이어야 합니다" }

            return key
        }

        private fun keyId(publicKey: RSAPublicKey): String {
            return Jwks.builder().key(publicKey).idFromThumbprint().build().id
        }
    }
}
