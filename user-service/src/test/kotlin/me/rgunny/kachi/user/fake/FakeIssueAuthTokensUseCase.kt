package me.rgunny.kachi.user.fake

import me.rgunny.kachi.user.application.port.inbound.auth.IssueAuthTokensUseCase
import me.rgunny.kachi.user.application.port.inbound.auth.model.IssueAuthTokensCommand
import me.rgunny.kachi.user.application.port.inbound.auth.model.IssueAuthTokensResult
import me.rgunny.kachi.user.fixture.UserTestFixture
import java.time.Duration

/** 고정된 토큰을 돌려주고 받은 요청을 기록하는 토큰 발급. */
class FakeIssueAuthTokensUseCase : IssueAuthTokensUseCase {
    var command: IssueAuthTokensCommand? = null

    override fun issue(command: IssueAuthTokensCommand): IssueAuthTokensResult {
        this.command = command

        return IssueAuthTokensResult(
            accessToken = "access-token",
            accessTokenExpiresAt = UserTestFixture.NOW.plus(Duration.ofMinutes(15)),
            refreshToken = "refresh-token",
            refreshTokenExpiresAt = UserTestFixture.NOW.plus(Duration.ofDays(14))
        )
    }
}
