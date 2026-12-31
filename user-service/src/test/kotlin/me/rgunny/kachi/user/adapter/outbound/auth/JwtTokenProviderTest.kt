package me.rgunny.kachi.user.adapter.outbound.auth

import io.jsonwebtoken.JwtBuilder
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.SecureDigestAlgorithm
import me.rgunny.kachi.user.application.token.TokenRole
import me.rgunny.kachi.user.application.token.TokenType
import me.rgunny.kachi.user.domain.UserId
import me.rgunny.kachi.user.fixture.UserTestFixture
import me.rgunny.kachi.user.support.TestRsaKeys
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.security.Key
import java.security.PrivateKey
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Date
import java.util.UUID
import javax.crypto.spec.SecretKeySpec
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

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

            val token = tokenProvider.createAccessToken(userId, TokenRole.USER)

            val claims = tokenProvider.parse(token.value)
            assertEquals(token.id, claims.id)
            assertEquals(userId, claims.userId)
            assertEquals(JwtTokenType.ACCESS, claims.type)
            assertEquals(TokenRole.USER, claims.role)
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
    @DisplayName("parseToken()")
    inner class ParseToken {

        @Test
        @DisplayName("같은 토큰의 jti를 application token model로 전달한다")
        fun parseTokenId() {
            val token = tokenProvider.createRefreshToken(UserId.newId())

            val parsedToken = tokenProvider.parseToken(token.value)

            assertEquals(token.id, parsedToken?.id)
        }

        @Test
        @DisplayName("서명과 만료 시간이 유효하면 내용을 읽는다")
        fun validToken() {
            val token = tokenProvider.createAccessToken(UserId.newId(), TokenRole.USER)

            assertNotNull(tokenProvider.parseToken(token.value))
        }

        @Test
        @DisplayName("모르는 키로 서명된 token이면 null이다")
        fun unknownKey() {
            val token = tokenProvider(OTHER_KEYS).createAccessToken(UserId.newId(), TokenRole.USER)

            assertNull(tokenProvider.parseToken(token.value))
        }

        @Test
        @DisplayName("키의 이름은 맞지만 다른 키로 서명된 token이면 null이다")
        fun forgedSignature() {
            val token = createSignedToken(signingKey = OTHER_KEYS.signingKey)

            assertNull(tokenProvider.parseToken(token))
        }

        @Test
        @DisplayName("함께 쓸 공개 키로 확인되는 token이면 내용을 읽는다")
        fun additionalPublicKey() {
            val token = tokenProvider(OTHER_KEYS).createAccessToken(UserId.newId(), TokenRole.USER)
            val keys = JwtKeySet(TestRsaKeys.privateKeyOf(KEY_PAIR), listOf(TestRsaKeys.publicKeyOf(OTHER_KEY_PAIR)))

            assertNotNull(tokenProvider(keys).parseToken(token.value))
        }

        @Test
        @DisplayName("공개 키를 HMAC의 비밀 값으로 써서 서명한 token이면 null이다")
        fun publicKeyAsHmacSecret() {
            val token = signedWith(SecretKeySpec(KEY_PAIR.public.encoded, "HmacSHA256"), Jwts.SIG.HS256)

            assertNull(tokenProvider.parseToken(token))
        }

        @Test
        @DisplayName("RS256이 아닌 알고리즘으로 서명된 token이면 null이다")
        fun otherAlgorithm() {
            val token = signedWith(KEYS.signingKey, Jwts.SIG.RS512)

            assertNull(tokenProvider.parseToken(token))
        }

        @Test
        @DisplayName("서명이 없는 token이면 null이다")
        fun unsignedToken() {
            val token = tokenBuilder().compact()

            assertNull(tokenProvider.parseToken(token))
        }

        @Test
        @DisplayName("키의 이름이 없으면 null이다")
        fun missingKeyId() {
            val token = createSignedToken(keyId = null)

            assertNull(tokenProvider.parseToken(token))
        }

        @Test
        @DisplayName("발급자가 다르면 null이다")
        fun otherIssuer() {
            assertNull(tokenProvider.parseToken(createSignedToken(issuer = "other")))
        }

        @Test
        @DisplayName("받을 곳이 다르면 null이다")
        fun otherAudience() {
            assertNull(tokenProvider.parseToken(createSignedToken(audience = "other")))
        }

        @Test
        @DisplayName("만료된 token이면 null이다")
        fun expiredToken() {
            val token = tokenProvider.createAccessToken(UserId.newId(), TokenRole.USER)
            val expiredClock = Clock.fixed(issuedAt.plus(Duration.ofMinutes(16)), ZoneOffset.UTC)

            assertNull(tokenProvider(KEYS, expiredClock).parseToken(token.value))
        }

        @Test
        @DisplayName("읽는 도중에 만료 시각이 지나도 처음 본 시각으로 확인하고 읽는다")
        fun tokenExpiringWhileParsing() {
            val token = tokenProvider.createAccessToken(UserId.newId(), TokenRole.USER)
            val expiringClock = clockOf(token.expiresAt.minusMillis(1), token.expiresAt.plusMillis(1))

            assertNotNull(tokenProvider(KEYS, expiringClock).parseToken(token.value))
        }

        @Test
        @DisplayName("type claim이 없으면 null이다")
        fun missingTypeClaim() {
            val token = createSignedToken(claims = mapOf("role" to TokenRole.USER.name))

            assertNull(tokenProvider.parseToken(token))
        }

        @Test
        @DisplayName("jti claim이 없으면 null이다")
        fun missingTokenIdClaim() {
            val token = createSignedToken(
                claims = mapOf(
                    "type" to JwtTokenType.ACCESS.name,
                    "role" to TokenRole.USER.name
                ),
                tokenId = null
            )

            assertNull(tokenProvider.parseToken(token))
        }

        @Test
        @DisplayName("만료 시각이 없으면 null이다")
        fun missingExpiration() {
            val token = tokenBuilder().expiration(null).signWith(KEYS.signingKey, Jwts.SIG.RS256).compact()

            assertNull(tokenProvider.parseToken(token))
        }

        @Test
        @DisplayName("access token에 role claim이 없으면 null이다")
        fun accessTokenWithoutRoleClaim() {
            val token = createSignedToken(claims = mapOf("type" to JwtTokenType.ACCESS.name))

            assertNull(tokenProvider.parseToken(token))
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

        @Test
        @DisplayName("받은 시각에 만료되는 refresh token을 발급한다")
        fun issueUntil() {
            val userId = UserId.newId()
            val expiresAt = issuedAt.plus(Duration.ofHours(12))

            val token = assertNotNull(tokenProvider.issueRefreshToken(userId, expiresAt))

            val parsed = assertNotNull(tokenProvider.parseToken(token.value))
            assertEquals(expiresAt, token.expiresAt)
            assertEquals(expiresAt, parsed.expiresAt)
            assertEquals(TokenType.REFRESH, parsed.type)
            assertEquals(userId, parsed.userId)
        }

        @Test
        @DisplayName("이미 지난 시각으로는 refresh token을 발급하지 않는다")
        fun rejectPastExpiry() {
            assertNull(tokenProvider.issueRefreshToken(UserId.newId(), issuedAt))
            assertNull(tokenProvider.issueRefreshToken(UserId.newId(), issuedAt.minusMillis(1)))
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

    private fun clockOf(vararg instants: Instant): Clock {
        val remaining = ArrayDeque(instants.toList())

        return object : Clock() {
            override fun getZone(): ZoneId = ZoneOffset.UTC

            override fun withZone(zone: ZoneId): Clock = this

            override fun instant(): Instant = remaining.removeFirst()
        }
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
        private val ACCESS_CLAIMS = mapOf("type" to JwtTokenType.ACCESS.name, "role" to TokenRole.USER.name)
        private val KEY_PAIR = TestRsaKeys.newKeyPair()
        private val OTHER_KEY_PAIR = TestRsaKeys.newKeyPair()
        private val KEYS = JwtKeySet(TestRsaKeys.privateKeyOf(KEY_PAIR))
        private val OTHER_KEYS = JwtKeySet(TestRsaKeys.privateKeyOf(OTHER_KEY_PAIR))
    }
}
