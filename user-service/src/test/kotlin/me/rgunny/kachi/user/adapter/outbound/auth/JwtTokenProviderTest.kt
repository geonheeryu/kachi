package me.rgunny.kachi.user.adapter.outbound.auth

import io.jsonwebtoken.JwtBuilder
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.SecureDigestAlgorithm
import me.rgunny.kachi.user.domain.UserId
import me.rgunny.kachi.user.domain.UserRole
import me.rgunny.kachi.user.fixture.UserTestFixture
import me.rgunny.kachi.user.support.TestRsaKeys
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.security.Key
import java.security.PrivateKey
import java.time.Clock
import java.time.Duration
import java.time.ZoneOffset
import java.util.Date
import java.util.UUID
import javax.crypto.spec.SecretKeySpec
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

@DisplayName("JwtTokenProvider")
class JwtTokenProviderTest {

    private val issuedAt = UserTestFixture.NOW
    private val clock = UserTestFixture.CLOCK
    private val accessTokenTtl = Duration.ofMinutes(15)
    private val refreshTokenTtl = Duration.ofDays(14)
    private val tokenProvider = tokenProvider(KEYS)

    @Nested
    @DisplayName("createAccessToken()")
    inner class CreateAccessToken {

        @Test
        @DisplayName("사용자 ID와 권한을 포함한 access token을 생성한다")
        fun createAccessToken() {
            val userId = UserId.newId()

            val token = tokenProvider.createAccessToken(userId, UserRole.USER)

            val claims = tokenProvider.parse(token.value)
            assertEquals(token.id, claims.id)
            assertEquals(userId, claims.userId)
            assertEquals(JwtTokenType.ACCESS, claims.type)
            assertEquals(UserRole.USER, claims.role)
            assertEquals(issuedAt.plus(Duration.ofMinutes(15)), token.expiresAt)
        }
    }

    @Nested
    @DisplayName("createRefreshToken()")
    inner class CreateRefreshToken {

        @Test
        @DisplayName("사용자 ID를 포함한 refresh token을 생성한다")
        fun createRefreshToken() {
            val userId = UserId.newId()

            val token = tokenProvider.createRefreshToken(userId)

            val claims = tokenProvider.parse(token.value)
            assertEquals(token.id, claims.id)
            assertEquals(userId, claims.userId)
            assertEquals(JwtTokenType.REFRESH, claims.type)
            assertEquals(null, claims.role)
            assertEquals(issuedAt.plus(Duration.ofDays(14)), token.expiresAt)
        }
    }

    @Nested
    @DisplayName("isValid()")
    inner class IsValid {

        @Test
        @DisplayName("서명과 만료 시간이 유효하면 true를 반환한다")
        fun validToken() {
            val token = tokenProvider.createAccessToken(UserId.newId(), UserRole.USER)

            assertTrue(tokenProvider.isValid(token.value))
        }

        @Test
        @DisplayName("모르는 키로 서명된 token이면 false를 반환한다")
        fun unknownKey() {
            val token = tokenProvider(OTHER_KEYS).createAccessToken(UserId.newId(), UserRole.USER)

            assertFalse(tokenProvider.isValid(token.value))
        }

        @Test
        @DisplayName("키의 이름은 맞지만 다른 키로 서명된 token이면 false를 반환한다")
        fun forgedSignature() {
            val token = createSignedToken(signingKey = OTHER_KEYS.signingKey)

            assertFalse(tokenProvider.isValid(token))
        }

        @Test
        @DisplayName("함께 제공하는 공개 키로 확인되는 token이면 true를 반환한다")
        fun additionalPublicKey() {
            val token = tokenProvider(OTHER_KEYS).createAccessToken(UserId.newId(), UserRole.USER)
            val keys = JwtKeySet(TestRsaKeys.privateKeyOf(KEY_PAIR), listOf(TestRsaKeys.publicKeyOf(OTHER_KEY_PAIR)))

            assertTrue(tokenProvider(keys).isValid(token.value))
        }

        @Test
        @DisplayName("공개 키를 HMAC의 비밀 값으로 써서 서명한 token이면 false를 반환한다")
        fun publicKeyAsHmacSecret() {
            val token = signedWith(SecretKeySpec(KEY_PAIR.public.encoded, "HmacSHA256"), Jwts.SIG.HS256)

            assertFalse(tokenProvider.isValid(token))
        }

        @Test
        @DisplayName("RS256이 아닌 알고리즘으로 서명된 token이면 false를 반환한다")
        fun otherAlgorithm() {
            val token = signedWith(KEYS.signingKey, Jwts.SIG.RS512)

            assertFalse(tokenProvider.isValid(token))
        }

        @Test
        @DisplayName("서명이 없는 token이면 false를 반환한다")
        fun unsignedToken() {
            val token = tokenBuilder().compact()

            assertFalse(tokenProvider.isValid(token))
        }

        @Test
        @DisplayName("키의 이름이 없으면 false를 반환한다")
        fun missingKeyId() {
            val token = createSignedToken(keyId = null)

            assertFalse(tokenProvider.isValid(token))
        }

        @Test
        @DisplayName("발급자가 다르면 false를 반환한다")
        fun otherIssuer() {
            assertFalse(tokenProvider.isValid(createSignedToken(issuer = "other")))
        }

        @Test
        @DisplayName("받을 곳이 다르면 false를 반환한다")
        fun otherAudience() {
            assertFalse(tokenProvider.isValid(createSignedToken(audience = "other")))
        }

        @Test
        @DisplayName("만료된 token이면 false를 반환한다")
        fun expiredToken() {
            val token = tokenProvider.createAccessToken(UserId.newId(), UserRole.USER)
            val expiredClock = Clock.fixed(issuedAt.plus(Duration.ofMinutes(16)), ZoneOffset.UTC)

            assertFalse(tokenProvider(KEYS, expiredClock).isValid(token.value))
        }

        @Test
        @DisplayName("type claim이 없으면 false를 반환한다")
        fun missingTypeClaim() {
            val token = createSignedToken(claims = mapOf("role" to UserRole.USER.name))

            assertFalse(tokenProvider.isValid(token))
        }

        @Test
        @DisplayName("jti claim이 없으면 false를 반환한다")
        fun missingTokenIdClaim() {
            val token = createSignedToken(
                claims = mapOf(
                    "type" to JwtTokenType.ACCESS.name,
                    "role" to UserRole.USER.name
                ),
                tokenId = null
            )

            assertFalse(tokenProvider.isValid(token))
        }

        @Test
        @DisplayName("access token에 role claim이 없으면 false를 반환한다")
        fun accessTokenWithoutRoleClaim() {
            val token = createSignedToken(claims = mapOf("type" to JwtTokenType.ACCESS.name))

            assertFalse(tokenProvider.isValid(token))
        }
    }

    @Nested
    @DisplayName("parseToken()")
    inner class ParseToken {

        @Test
        @DisplayName("같은 토큰의 jti를 application token model로 전달한다")
        fun parseTokenId() {
            val token = tokenProvider.createRefreshToken(UserId.newId())

            val parsedToken = tokenProvider.parseToken(token.value)

            assertEquals(token.id, parsedToken.id)
        }
    }

    @Nested
    @DisplayName("issueRefreshToken()")
    inner class IssueRefreshToken {

        @Test
        @DisplayName("새로 발급한 refresh token마다 다른 jti를 가진다")
        fun issueDifferentTokenId() {
            val userId = UserId.newId()

            val firstToken = tokenProvider.issueRefreshToken(userId)
            val secondToken = tokenProvider.issueRefreshToken(userId)

            assertNotEquals(firstToken.id, secondToken.id)
        }
    }

    private fun tokenProvider(keys: JwtKeySet, clock: Clock = this.clock): JwtTokenProvider {
        return JwtTokenProvider(
            keys = keys,
            accessTokenTtl = accessTokenTtl,
            refreshTokenTtl = refreshTokenTtl,
            clock = clock
        )
    }

    private fun createSignedToken(
        claims: Map<String, Any> = ACCESS_CLAIMS,
        tokenId: String? = UUID.randomUUID().toString(),
        issuer: String = "kachi-user-service",
        audience: String = "kachi-api",
        keyId: String? = KEYS.signingKeyId,
        signingKey: PrivateKey = KEYS.signingKey
    ): String {
        return tokenBuilder(claims, tokenId, issuer, audience, keyId)
            .signWith(signingKey, Jwts.SIG.RS256)
            .compact()
    }

    private fun <K : Key> signedWith(key: K, algorithm: SecureDigestAlgorithm<in K, *>): String {
        return tokenBuilder().signWith(key, algorithm).compact()
    }

    private fun tokenBuilder(
        claims: Map<String, Any> = ACCESS_CLAIMS,
        tokenId: String? = UUID.randomUUID().toString(),
        issuer: String = "kachi-user-service",
        audience: String = "kachi-api",
        keyId: String? = KEYS.signingKeyId
    ): JwtBuilder {
        val builder = Jwts.builder()
            .issuer(issuer)
            .audience().add(audience).and()
            .subject(UserId.newId().value.toString())
            .claims(claims)
            .issuedAt(Date.from(issuedAt))
            .expiration(Date.from(issuedAt.plus(accessTokenTtl)))

        keyId?.let { builder.header().keyId(it) }
        tokenId?.let(builder::id)

        return builder
    }

    companion object {
        private val ACCESS_CLAIMS = mapOf("type" to JwtTokenType.ACCESS.name, "role" to UserRole.USER.name)
        private val KEY_PAIR = TestRsaKeys.newKeyPair()
        private val OTHER_KEY_PAIR = TestRsaKeys.newKeyPair()
        private val KEYS = JwtKeySet(TestRsaKeys.privateKeyOf(KEY_PAIR))
        private val OTHER_KEYS = JwtKeySet(TestRsaKeys.privateKeyOf(OTHER_KEY_PAIR))
    }
}
