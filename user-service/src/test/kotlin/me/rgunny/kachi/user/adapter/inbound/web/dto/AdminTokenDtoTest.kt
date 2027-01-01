package me.rgunny.kachi.user.adapter.inbound.web.dto

import kotlin.test.assertFalse
import me.rgunny.kachi.user.fixture.UserTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("관리자의 토큰 요청과 응답")
class AdminTokenDtoTest {

    @Test
    @DisplayName("관리자의 토큰 요청과 응답을 문자열로 바꿔도 토큰이 드러나지 않는다")
    fun hideTokens() {
        val request = AdminRefreshTokenRequest(refreshToken = "secret-refresh")
        val response = AdminTokenResponse(
            accessToken = "secret-access",
            accessTokenExpiresAt = UserTestFixture.NOW,
            refreshToken = "secret-refresh",
            refreshTokenExpiresAt = UserTestFixture.NOW
        )

        assertFalse("secret" in request.toString())
        assertFalse("secret" in response.toString())
    }
}
