package me.rgunny.kachi.gateway.adapter.inbound.web.login

import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.gateway.fixture.UserLoginFixture
import me.rgunny.kachi.gateway.support.GatewayIntegrationTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension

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
        issueNext()
        val gate = holdAuthResponse()

        // 1. 한 요청의 재발급이 답을 기다리는 동안 나머지 요청이 lock을 시도하게 한다.
        val first = CompletableFuture.supplyAsync { send("GET", "/api/v1/me", headers) }
        assertTrue(userService.awaitAuthReceived())
        clock.clearReads()
        val others = List(WAITING_REQUESTS) { CompletableFuture.supplyAsync { send("GET", "/api/v1/me", headers) } }
        assertTrue(clock.awaitReads(READS_UNTIL_WAITING))

        // 2. 재발급이 끝나면 모두 그 토큰으로 전달한다.
        gate.countDown()
        val statuses = (others + first).map { it.get(10, TimeUnit.SECONDS).statusCode() }

        assertEquals(List(WAITING_REQUESTS + 1) { 200 }, statuses)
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

        clock.now = UserLoginFixture.NOW
        assertEquals(401, send("GET", "/api/v1/me", headers).statusCode())
    }

    @Test
    fun `로그인한 지 30일이 된 세션은 지우고 401로 답한다`() {
        val headers = loggedInHeaders()
        userService.clearAuthReceived()
        clock.now = UserLoginFixture.NOW + Duration.ofDays(30)

        val response = send("GET", "/api/v1/me", headers)

        assertEquals(401, response.statusCode())
        assertTrue("LOGIN_REQUIRED" in response.body())
        assertTrue("Max-Age=0" in setCookie(response, SESSION_COOKIE))
        assertEquals(listOf("refresh-1"), revokedTokens())
        assertTrue(userService.received.isEmpty())
    }

    @ParameterizedTest
    @CsvSource("401, SERVICE_TOKEN_REQUIRED", "403, SERVICE_CALLER_NOT_ALLOWED", "500, X")
    @ExtendWith(OutputCaptureExtension::class)
    fun `재발급 API가 거절이 아닌 까닭으로 실패하면 세션을 남기고 502로 답한다`(status: Int, code: String, output: CapturedOutput) {
        val headers = expiredLogin()
        userService.failAuth(status, code)

        val response = send("GET", "/api/v1/me", headers)

        assertEquals(502, response.statusCode())
        assertTrue("UPSTREAM_UNAVAILABLE" in response.body())
        assertTrue(userService.received.isEmpty())
        assertTrue("route=user-api, method=GET, status=502, exception=AuthServiceException" in output.out)

        issueNext()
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

    @Test
    fun `재발급하는 사이에 로그아웃하면 401이고 새 refresh token까지 폐기한다`() {
        val headers = expiredLogin()
        issueNext()
        val gate = holdAuthResponse()

        // 1. 재발급이 답을 기다리는 동안 로그아웃이 세션을 지우고 옛 토큰의 폐기를 부르게 한다.
        val request = CompletableFuture.supplyAsync { send("GET", "/api/v1/me", headers) }
        assertTrue(userService.awaitAuthReceived())
        val logout = CompletableFuture.supplyAsync { send("POST", "/logout", headers) }
        assertTrue(userService.awaitAuthReceived())

        // 2. 늦게 온 재발급의 결과로 세션이 되살아나지 않는다.
        gate.countDown()

        assertEquals(204, logout.get(10, TimeUnit.SECONDS).statusCode())
        assertEquals(401, request.get(10, TimeUnit.SECONDS).statusCode())
        assertEquals(listOf("refresh-1", "refresh-2"), revokedTokens())
        assertTrue(userService.received.isEmpty())
        assertEquals(401, send("GET", "/api/v1/me", headers).statusCode())
    }

    @Test
    fun `탈퇴 요청이 토큰을 재발급했으면 새 refresh token을 폐기한다`() {
        val headers = expiredLogin()
        issueNext()

        assertEquals(200, send("DELETE", "/api/v1/me", headers).statusCode())

        assertEquals(listOf("refresh-2"), revokedTokens())
        assertEquals(401, send("GET", "/api/v1/me", headers).statusCode())
    }

    private fun expiredLogin(): Map<String, String> {
        val headers = loggedInHeaders()
        clock.now = UserLoginFixture.EXPIRES_AT
        userService.clearAuthReceived()

        return headers
    }

    private fun issueNext() {
        userService.issueNext("access-2", UserLoginFixture.EXPIRES_AT + Duration.ofMinutes(15), "refresh-2")
    }

    private fun holdAuthResponse(): CountDownLatch {
        return CountDownLatch(1).also { userService.authResponseGate = it }
    }

    private fun revokedTokens(): List<String> {
        return userService.authReceived
            .filter { it.uri == "/api/v1/internal/auth/logout" }
            .map { it.body.substringAfter(""""refreshToken":"""").substringBefore('"') }
    }

    private companion object {

        const val WAITING_REQUESTS = 9

        /** 적어도 한 요청이 lock을 얻지 못하고 기다리기 시작했음을 보이는 시계 읽기 횟수. */
        const val READS_UNTIL_WAITING = WAITING_REQUESTS * 2 + 1
    }
}
