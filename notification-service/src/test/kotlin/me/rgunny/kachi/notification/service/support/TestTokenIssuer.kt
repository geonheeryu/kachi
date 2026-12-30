package me.rgunny.kachi.notification.service.support

import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.RSASSASigner
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.RSAKey
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import com.sun.net.httpserver.HttpServer
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture.NOW
import java.net.InetAddress
import java.net.InetSocketAddress
import java.time.Duration
import java.util.Date
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/** user-service처럼 토큰을 서명하고 공개 키를 HTTP로 제공하는 테스트 서버. */
class TestTokenIssuer : AutoCloseable {
    private val key = newKey(KEY_ID)
    private val publicKeys = CopyOnWriteArrayList(listOf(key.toPublicJWK()))
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/.well-known/jwks.json") { exchange ->
            val body = JWKSet(publicKeys.toList()).toString().toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(if (available) 200 else 503, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        start()
    }

    /** 공개 키 요청에 성공으로 답할지. */
    @Volatile
    var available = true

    val baseUrl: String = "http://localhost:${server.address.port}"

    /** [newKey]의 공개 키를 더 제공하는 함수. */
    fun publish(newKey: RSAKey) {
        publicKeys.add(newKey.toPublicJWK())
    }

    /** 사용자의 access token에서 [customize]로 고친 토큰을 만드는 함수. */
    fun token(
        signingKey: RSAKey = key,
        keyId: String? = signingKey.keyID,
        customize: JWTClaimsSet.Builder.() -> Unit = {}
    ): String {
        val claims = JWTClaimsSet.Builder()
            .issuer("kachi-user-service")
            .audience("kachi-api")
            .subject(UUID.randomUUID().toString())
            .claim("type", "ACCESS")
            .claim("role", "USER")
            .issueTime(Date.from(NOW))
            .expirationTime(Date.from(EXPIRES_AT))
            .apply(customize)
            .build()
        val header = JWSHeader.Builder(JWSAlgorithm.RS256).keyID(keyId).build()

        return SignedJWT(header, claims).apply { sign(RSASSASigner(signingKey)) }.serialize()
    }

    override fun close() = server.stop(0)

    companion object {
        const val KEY_ID = "test-key"

        /** 테스트를 돌리는 시각보다 늦은 만료 시각. */
        private val EXPIRES_AT = NOW.plus(Duration.ofDays(36_500))

        /** [keyId]를 식별자로 갖는 RSA 키를 만드는 함수. */
        fun newKey(keyId: String): RSAKey = RSAKeyGenerator(2048).keyID(keyId).generate()
    }
}
