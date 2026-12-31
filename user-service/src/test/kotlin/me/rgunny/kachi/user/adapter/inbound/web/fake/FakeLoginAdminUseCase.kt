package me.rgunny.kachi.user.adapter.inbound.web.fake

import me.rgunny.kachi.user.application.port.inbound.admin.LoginAdminUseCase
import me.rgunny.kachi.user.application.port.inbound.admin.model.LoginAdminCommand
import me.rgunny.kachi.user.application.port.inbound.admin.model.LoginAdminResult
import me.rgunny.kachi.user.fixture.UserTestFixture

/**
 * 고정된 토큰을 돌려주는 가짜 관리자 로그인.
 */
class FakeLoginAdminUseCase : LoginAdminUseCase {

    override fun login(command: LoginAdminCommand): LoginAdminResult {
        return LoginAdminResult(
            accessToken = "access-token",
            accessTokenExpiresAt = UserTestFixture.NOW,
            refreshToken = "refresh-token",
            refreshTokenExpiresAt = UserTestFixture.NOW
        )
    }
}
