package me.rgunny.kachi.user.adapter.outbound.auth

import io.jsonwebtoken.Header
import io.jsonwebtoken.JwsHeader
import io.jsonwebtoken.JwtException
import io.jsonwebtoken.Jwts
import me.rgunny.kachi.user.application.port.outbound.auth.TokenPort
import me.rgunny.kachi.user.application.token.IssuedToken
import me.rgunny.kachi.user.application.token.ParsedToken
import me.rgunny.kachi.user.application.token.TokenRole
import me.rgunny.kachi.user.application.token.TokenType
import me.rgunny.kachi.user.domain.UserId
import java.security.interfaces.RSAPublicKey
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.Date
import java.util.UUID

/**
 * 로그인 토큰을 RS256으로 서명하고 확인하는 어댑터.
 */
class JwtTokenProvider(
    private val keys: JwtKeySet,
    private val accessTokenTtl: Duration,
    private val refreshTokenTtl: Duration,
    private val clock: Clock
) : TokenPort {

    fun createAccessToken(
        userId: UserId,
        role: TokenRole
    ): JwtToken {
        val issuedAt = Instant.now(clock)

        return createToken(
            userId = userId,
            type = JwtTokenType.ACCESS,
            issuedAt = issuedAt,
            expiresAt = issuedAt.plus(accessTokenTtl),
            claims = mapOf(ROLE_CLAIM to role.name)
        )
    }

    fun createRefreshToken(userId: UserId): JwtToken {
        val issuedAt = Instant.now(clock)

        return createRefreshToken(userId, issuedAt, issuedAt.plus(refreshTokenTtl))
    }

    override fun issueAccessToken(userId: UserId, role: TokenRole): IssuedToken {
        return createAccessToken(userId, role).toIssuedToken()
    }

    override fun issueRefreshToken(userId: UserId): IssuedToken {
        return createRefreshToken(userId).toIssuedToken()
    }

    override fun issueRefreshToken(userId: UserId, expiresAt: Instant): IssuedToken? {
        val issuedAt = Instant.now(clock)
        if (!expiresAt.isAfter(issuedAt)) {
            return null
        }

        return createRefreshToken(userId, issuedAt, expiresAt).toIssuedToken()
    }

    override fun parseToken(token: String): ParsedToken? {
        val claims = try {
            parse(token)
        } catch (exception: JwtException) {
            return null
        } catch (exception: IllegalArgumentException) {
            return null
        }

        return ParsedToken(
            id = claims.id,
            userId = claims.userId,
            type = TokenType.valueOf(claims.type.name),
            role = claims.role,
            expiresAt = claims.expiresAt
        )
    }

    fun parse(token: String): JwtTokenClaims {
        val claims = Jwts.parser()
            .keyLocator(::verificationKey)
            .requireIssuer(ISSUER)
            .requireAudience(AUDIENCE)
            .clock { Date.from(Instant.now(clock)) }
            .build()
            .parseSignedClaims(token)
            .payload

        val type = JwtTokenType.valueOf(requiredClaim(claims.get(TYPE_CLAIM, String::class.java), TYPE_CLAIM))
        val role = claims.get(ROLE_CLAIM, String::class.java)?.let(TokenRole::valueOf)

        if (type == JwtTokenType.ACCESS) {
            require(role != null) { "access token에는 role claim이 필요합니다" }
        }

        return JwtTokenClaims(
            id = requiredClaim(claims.id, "jti"),
            userId = UserId.of(UUID.fromString(requiredClaim(claims.subject, "sub"))),
            type = type,
            role = role,
            expiresAt = requiredClaim(claims.expiration, "exp").toInstant()
        )
    }

    private fun JwtToken.toIssuedToken(): IssuedToken {
        return IssuedToken(
            id = id,
            value = value,
            expiresAt = expiresAt
        )
    }

    private fun createRefreshToken(userId: UserId, issuedAt: Instant, expiresAt: Instant): JwtToken {
        return createToken(
            userId = userId,
            type = JwtTokenType.REFRESH,
            issuedAt = issuedAt,
            expiresAt = expiresAt,
            claims = emptyMap()
        )
    }

    private fun createToken(
        userId: UserId,
        type: JwtTokenType,
        issuedAt: Instant,
        expiresAt: Instant,
        claims: Map<String, Any>
    ): JwtToken {
        require(expiresAt.isAfter(issuedAt)) { "JWT 만료 시각은 발급 시각보다 뒤여야 합니다" }

        val tokenId = UUID.randomUUID().toString()
        val token = Jwts.builder()
            .header().keyId(keys.signingKeyId).and()
            .issuer(ISSUER)
            .audience().add(AUDIENCE).and()
            .id(tokenId)
            .subject(userId.value.toString())
            .claim(TYPE_CLAIM, type.name)
            .claims(claims)
            .issuedAt(Date.from(issuedAt))
            .expiration(Date.from(expiresAt))
            .signWith(keys.signingKey, Jwts.SIG.RS256)
            .compact()

        return JwtToken(
            id = tokenId,
            value = token,
            expiresAt = expiresAt
        )
    }

    private fun verificationKey(header: Header): RSAPublicKey? {
        return (header as? JwsHeader)
            ?.takeIf { it.algorithm == Jwts.SIG.RS256.id }
            ?.let { keys.publicKeys[it.keyId] }
    }

    companion object {
        private const val ISSUER = "kachi-user-service"
        private const val AUDIENCE = "kachi-api"
        private const val TYPE_CLAIM = "type"
        private const val ROLE_CLAIM = "role"

        private fun <T : Any> requiredClaim(
            value: T?,
            name: String
        ): T {
            return requireNotNull(value) { "JWT $name claim이 필요합니다" }
        }
    }
}
