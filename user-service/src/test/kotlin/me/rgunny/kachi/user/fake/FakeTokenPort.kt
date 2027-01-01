package me.rgunny.kachi.user.fake

import me.rgunny.kachi.user.application.port.outbound.auth.TokenPort
import me.rgunny.kachi.user.application.token.IssuedToken
import me.rgunny.kachi.user.application.token.ParsedToken
import me.rgunny.kachi.user.application.token.TokenRole
import me.rgunny.kachi.user.domain.UserId
import me.rgunny.kachi.user.fixture.UserTestFixture
import java.time.Instant

/** 사용자 id와 역할을 이은 값을 access token으로 발급하는 가짜 토큰 포트. */
class FakeTokenPort : TokenPort {

    override fun issueAccessToken(userId: UserId, role: TokenRole): IssuedToken {
        return IssuedToken(id = "access-token-id", value = "$userId:$role", expiresAt = UserTestFixture.NOW)
    }

    override fun issueRefreshToken(userId: UserId): IssuedToken = error("refresh token을 발급하지 않는다")

    override fun issueRefreshToken(userId: UserId, expiresAt: Instant): IssuedToken? = error("refresh token을 발급하지 않는다")

    override fun parseToken(token: String): ParsedToken? = error("토큰을 읽지 않는다")
}
