package me.rgunny.kachi.e2e.support

import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Jwks
import java.security.KeyPair
import java.security.interfaces.RSAPublicKey
import java.time.Duration
import java.time.Instant
import java.util.Date
import java.util.UUID

/**
 * user-service의 공개 API가 요구하는 access token을 테스트가 직접 만든다.
 *
 * user-service에는 OAuth2 로그인밖에 없어 HTTP만으로는 토큰을 받을 수 없다.
 * 테스트가 user-service 컨테이너에 넘긴 개인 키로 서명하고,
 * header와 claim 모양(`kid`, `iss`, `aud`, `sub`=userId, `type`=ACCESS, `role`)은 user-service의 `JwtTokenProvider`와 맞춘다.
 */
class JwtSupport(private val keyPair: KeyPair) {
    private val keyId: String = Jwks.builder().key(keyPair.public as RSAPublicKey).idFromThumbprint().build().id

    fun accessToken(userId: String, role: String = "USER"): String {
        val issuedAt = Instant.now()
        return Jwts.builder()
            .header().keyId(keyId).and()
            .issuer("kachi-user-service")
            .audience().add("kachi-api").and()
            .id(UUID.randomUUID().toString())
            .subject(userId)
            .claim("type", "ACCESS")
            .claim("role", role)
            .issuedAt(Date.from(issuedAt))
            .expiration(Date.from(issuedAt.plus(TTL)))
            .signWith(keyPair.private, Jwts.SIG.RS256)
            .compact()
    }

    private companion object {
        val TTL: Duration = Duration.ofMinutes(15)
    }
}
