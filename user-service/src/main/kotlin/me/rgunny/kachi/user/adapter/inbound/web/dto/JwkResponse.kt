package me.rgunny.kachi.user.adapter.inbound.web.dto

import me.rgunny.kachi.user.application.port.outbound.auth.model.TokenPublicKey
import java.math.BigInteger
import java.util.Base64

/**
 * RFC 7517 형식의 RSA 공개 키.
 */
data class JwkResponse(
    val kty: String,
    val use: String,
    val alg: String,
    val kid: String,
    /** modulus(부호 없는 big-endian 바이트의 base64url 표기). */
    val n: String,
    /** exponent(부호 없는 big-endian 바이트의 base64url 표기). */
    val e: String
) {

    companion object {
        fun from(key: TokenPublicKey): JwkResponse {
            return JwkResponse(
                kty = "RSA",
                use = "sig",
                alg = "RS256",
                kid = key.id,
                n = base64Url(key.value.modulus),
                e = base64Url(key.value.publicExponent)
            )
        }

        private fun base64Url(value: BigInteger): String {
            // 최상위 비트가 1인 수에 BigInteger가 붙이는 부호 바이트 제외
            val unsigned = value.toByteArray().dropWhile { it == 0.toByte() }.toByteArray()

            return Base64.getUrlEncoder().withoutPadding().encodeToString(unsigned)
        }
    }
}
