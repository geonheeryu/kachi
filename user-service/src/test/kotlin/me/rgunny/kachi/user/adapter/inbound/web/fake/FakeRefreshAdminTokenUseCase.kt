package me.rgunny.kachi.user.adapter.inbound.web.fake

import me.rgunny.kachi.user.application.port.inbound.admin.RefreshAdminTokenUseCase
import me.rgunny.kachi.user.application.port.inbound.admin.model.RefreshAdminTokenCommand
import me.rgunny.kachi.user.application.port.inbound.admin.model.RefreshAdminTokenResult
import me.rgunny.kachi.user.fixture.UserTestFixture

/**
 * 고정된 토큰을 돌려주는 가짜 관리자 토큰 재발급.
 */
class FakeRefreshAdminTokenUseCase : RefreshAdminTokenUseCase {

    override fun refresh(command: RefreshAdminTokenCommand): RefreshAdminTokenResult {
        return RefreshAdminTokenResult(
            accessToken = "access-token",
            accessTokenExpiresAt = UserTestFixture.NOW,
            refreshToken = "refresh-token",
            refreshTokenExpiresAt = UserTestFixture.NOW
        )
    }
}
