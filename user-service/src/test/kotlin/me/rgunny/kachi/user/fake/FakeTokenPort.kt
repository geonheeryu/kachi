package me.rgunny.kachi.user.fake

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.user.application.port.outbound.auth.TokenPort
import me.rgunny.kachi.user.application.token.IssuedToken
import me.rgunny.kachi.user.application.token.ParsedToken
import me.rgunny.kachi.user.application.token.TokenRole
import me.rgunny.kachi.user.application.token.TokenType
import me.rgunny.kachi.user.domain.UserId
import me.rgunny.kachi.user.fixture.UserTestFixture

/**
 * 발급한 토큰만 읽을 수 있는 메모리 토큰 포트.
 *
 * access token의 값은 사용자 id와 역할을 이은 문자열이다.
 */
class FakeTokenPort(private val clock: Clock = UserTestFixture.CLOCK) : TokenPort {

    private val issued = mutableMapOf<String, ParsedToken>()

    override fun issueAccessToken(userId: UserId, role: TokenRole): IssuedToken {
        return issue("$userId:$role", ParsedToken("access-token-id", userId, TokenType.ACCESS, role, UserTestFixture.NOW))
    }

    override fun issueRefreshToken(userId: UserId): IssuedToken = error("사용자의 refresh token을 발급하지 않는다")

    override fun issueRefreshToken(userId: UserId, expiresAt: Instant): IssuedToken? {
        if (!expiresAt.isAfter(Instant.now(clock))) {
            return null
        }

        val id = "refresh-token-${issued.size}"
        return issue("$userId:$id", ParsedToken(id, userId, TokenType.REFRESH, role = null, expiresAt = expiresAt))
    }

    override fun parseToken(token: String): ParsedToken? = issued[token]

    private fun issue(value: String, token: ParsedToken): IssuedToken {
        issued[value] = token

        return IssuedToken(id = token.id, value = value, expiresAt = token.expiresAt)
    }
}
