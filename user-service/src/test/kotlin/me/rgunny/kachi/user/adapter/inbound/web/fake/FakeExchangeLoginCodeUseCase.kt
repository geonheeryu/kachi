package me.rgunny.kachi.user.adapter.inbound.web.fake

import java.time.Duration
import me.rgunny.kachi.user.application.port.inbound.auth.ExchangeLoginCodeUseCase
import me.rgunny.kachi.user.application.port.inbound.auth.model.ExchangeLoginCodeCommand
import me.rgunny.kachi.user.application.port.inbound.auth.model.IssueAuthTokensResult
import me.rgunny.kachi.user.fixture.UserTestFixture

/** 받은 요청을 기록하고 정해 둔 토큰을 돌려주는 fake. */
class FakeExchangeLoginCodeUseCase : ExchangeLoginCodeUseCase {
    lateinit var command: ExchangeLoginCodeCommand
    var exception: RuntimeException? = null

    override fun exchange(command: ExchangeLoginCodeCommand): IssueAuthTokensResult {
        exception?.let { throw it }
        this.command = command

        return IssueAuthTokensResult(
            accessToken = "access-token",
            accessTokenExpiresAt = UserTestFixture.NOW.plus(Duration.ofMinutes(15)),
            refreshToken = "refresh-token",
            refreshTokenExpiresAt = UserTestFixture.NOW.plus(Duration.ofDays(14))
        )
    }
}
