package me.rgunny.kachi.gateway.adapter.inbound.web.login

import java.time.Duration
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.gateway.fixture.LoginTokensFixture
import me.rgunny.kachi.gateway.support.GatewayIntegrationTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class AccessTokenRelayIntegrationTest : GatewayIntegrationTest() {

    @Test
    fun `세션의 access token을 넣어 전달하고, 소셜 로그인 경로에는 넣지 않는다`() {
        val headers = mapOf("Cookie" to login())

        send("GET", "/api/v1/me", headers)
        send("GET", "/oauth2/authorization/google", headers)

        assertEquals(
            listOf(listOf("Bearer access-1"), null),
            userService.received.map { it.headers["authorization"] }
        )
    }

    @Test
    fun `access token이 끝난 세션에서 요청이 겹쳐도 한 번만 재발급한다`() {
        val headers = expiredLogin()
        userService.issueNext("access-2", LoginTokensFixture.EXPIRES_AT + Duration.ofMinutes(15), "refresh-2")

        val statuses = Executors.newVirtualThreadPerTaskExecutor().use { executor ->
            executor.invokeAll(List(10) { Callable { send("GET", "/api/v1/me", headers).statusCode() } }).map { it.get() }
        }

        assertEquals(List(10) { 200 }, statuses)
        val refresh = userService.authReceived.single()
        assertEquals("/api/v1/internal/auth/token/refresh", refresh.uri)
        assertEquals("""{"refreshToken":"refresh-1"}""", refresh.body)
        assertEquals(setOf(listOf("Bearer access-2")), userService.received.map { it.headers["authorization"] }.toSet())
    }

    @ParameterizedTest
    @CsvSource("401, INVALID_TOKEN", "403, INACTIVE_USER", "404, USER_NOT_FOUND")
    fun `refresh token이 거절되면 세션을 지우고 401로 답한다`(status: Int, code: String) {
        val headers = expiredLogin()
        userService.failAuth(status, code)

        val response = send("GET", "/api/v1/me", headers)

        assertEquals(401, response.statusCode())
        assertTrue("LOGIN_REQUIRED" in response.body())
        assertTrue("Max-Age=0" in setCookie(response, SESSION_COOKIE))
        assertTrue(userService.received.isEmpty())

        clock.now = LoginTokensFixture.NOW
        assertEquals(401, send("GET", "/api/v1/me", headers).statusCode())
    }

    @ParameterizedTest
    @CsvSource("401, SERVICE_TOKEN_REQUIRED", "403, SERVICE_CALLER_NOT_ALLOWED", "500, X")
    fun `재발급 API가 거절이 아닌 까닭으로 실패하면 세션을 남기고 502로 답한다`(status: Int, code: String) {
        val headers = expiredLogin()
        userService.failAuth(status, code)

        val response = send("GET", "/api/v1/me", headers)

        assertEquals(502, response.statusCode())
        assertTrue("UPSTREAM_UNAVAILABLE" in response.body())
        assertTrue(userService.received.isEmpty())

        userService.issueNext("access-2", LoginTokensFixture.EXPIRES_AT + Duration.ofMinutes(15), "refresh-2")
        assertEquals(200, send("GET", "/api/v1/me", headers).statusCode())
    }

    @Test
    fun `탈퇴하면 로그인 세션을 끝내고, 탈퇴하지 못하면 남긴다`() {
        val headers = loggedInHeaders()
        userService.status = 409

        assertEquals(409, send("DELETE", "/api/v1/me", headers).statusCode())
        userService.status = 200
        assertEquals(200, send("GET", "/api/v1/me", headers).statusCode())

        assertEquals(200, send("DELETE", "/api/v1/me", headers).statusCode())
        assertEquals("/api/v1/internal/auth/logout", userService.authReceived.last().uri)
        assertEquals(401, send("GET", "/api/v1/me", headers).statusCode())
    }

    private fun expiredLogin(): Map<String, String> {
        val headers = mapOf("Cookie" to login())
        clock.now = LoginTokensFixture.EXPIRES_AT
        userService.authReceived.clear()

        return headers
    }
}
