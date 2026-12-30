package me.rgunny.kachi.user.adapter.inbound.web

import me.rgunny.kachi.user.adapter.inbound.web.dto.ExchangeLoginCodeRequest
import me.rgunny.kachi.user.adapter.inbound.web.dto.LogoutRequest
import me.rgunny.kachi.user.adapter.inbound.web.dto.RefreshTokenRequest
import me.rgunny.kachi.user.adapter.inbound.web.fake.FakeExchangeLoginCodeUseCase
import me.rgunny.kachi.user.adapter.inbound.web.fake.FakeLogoutUseCase
import me.rgunny.kachi.user.adapter.inbound.web.fake.FakeRefreshTokenUseCase
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.http.HttpStatus
import kotlin.test.assertEquals

@DisplayName("InternalAuthController")
class InternalAuthControllerTest {

    @Test
    @DisplayName("로그인 코드를 access/refresh token으로 바꾸는 요청을 처리한다")
    fun exchangeLoginCode() {
        val useCase = FakeExchangeLoginCodeUseCase()
        val controller = InternalAuthController(
            exchangeLoginCodeUseCase = useCase,
            refreshTokenUseCase = FakeRefreshTokenUseCase(),
            logoutUseCase = FakeLogoutUseCase()
        )

        val response = controller.exchange(ExchangeLoginCodeRequest(code = "login-code", browserKey = "browser-key"))

        assertEquals(HttpStatus.OK, response.statusCode)
        assertEquals("login-code", useCase.command.code)
        assertEquals("browser-key", useCase.command.browserKey)
        assertEquals("access-token", response.body?.data?.accessToken)
        assertEquals("refresh-token", response.body?.data?.refreshToken)
    }

    @Test
    @DisplayName("refresh token으로 access/refresh token 갱신 요청을 처리한다")
    fun refreshToken() {
        val useCase = FakeRefreshTokenUseCase()
        val controller = InternalAuthController(
            exchangeLoginCodeUseCase = FakeExchangeLoginCodeUseCase(),
            refreshTokenUseCase = useCase,
            logoutUseCase = FakeLogoutUseCase()
        )

        val response = controller.refresh(RefreshTokenRequest(refreshToken = "refresh-token"))

        assertEquals(HttpStatus.OK, response.statusCode)
        assertEquals(true, response.body?.success)
        assertEquals(null, response.body?.error)
        assertEquals("refresh-token", useCase.command.refreshToken)
        assertEquals("access-token", response.body?.data?.accessToken)
        assertEquals("refresh-token", response.body?.data?.refreshToken)
    }

    @Test
    @DisplayName("refresh token 폐기 요청을 처리한다")
    fun logout() {
        val useCase = FakeLogoutUseCase()
        val controller = InternalAuthController(
            exchangeLoginCodeUseCase = FakeExchangeLoginCodeUseCase(),
            refreshTokenUseCase = FakeRefreshTokenUseCase(),
            logoutUseCase = useCase
        )

        val response = controller.logout(LogoutRequest(refreshToken = "refresh-token"))

        assertEquals(HttpStatus.OK, response.statusCode)
        assertEquals(true, response.body?.success)
        assertEquals(null, response.body?.error)
        assertEquals(null, response.body?.data)
        assertEquals("refresh-token", useCase.command.refreshToken)
    }
}
