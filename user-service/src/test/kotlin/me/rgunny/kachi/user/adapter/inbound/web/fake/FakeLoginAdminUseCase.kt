package me.rgunny.kachi.user.adapter.inbound.web.fake

import me.rgunny.kachi.user.application.port.inbound.admin.LoginAdminUseCase
import me.rgunny.kachi.user.application.port.inbound.admin.model.LoginAdminCommand
import me.rgunny.kachi.user.application.port.inbound.admin.model.LoginAdminResult
import me.rgunny.kachi.user.fixture.UserTestFixture

/**
 * 고정된 access token을 돌려주거나 [failure]를 던지는 가짜 관리자 로그인.
 */
class FakeLoginAdminUseCase(
    private val failure: RuntimeException? = null
) : LoginAdminUseCase {

    override fun login(command: LoginAdminCommand): LoginAdminResult {
        failure?.let { throw it }

        return LoginAdminResult(accessToken = "access-token", accessTokenExpiresAt = UserTestFixture.NOW)
    }
}
