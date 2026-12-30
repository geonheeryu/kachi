package me.rgunny.kachi.gateway.adapter.inbound.web.security

import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.gateway.support.GatewayIntegrationTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class CsrfAndLogoutIntegrationTest : GatewayIntegrationTest() {

    @ParameterizedTest
    @ValueSource(strings = ["POST /api/v1/me/keywords", "PUT /api/v1/me/channel-bindings/SLACK", "DELETE /api/v1/me/channel-bindings/SLACK", "POST /logout"])
    fun `CSRF token이 없거나 다른 세션의 것이면 403이고 전달하지 않는다`(request: String) {
        val (method, uri) = request.split(" ")
        val session = login()
        val otherToken = loggedInHeaders().getValue("X-CSRF-TOKEN")
        userService.authReceived.clear()

        for (headers in listOf(emptyMap(), mapOf("X-CSRF-TOKEN" to otherToken))) {
            val response = send(method, uri, headers + ("Cookie" to session))

            assertEquals(403, response.statusCode())
            assertTrue("INVALID_CSRF_TOKEN" in response.body())
        }
        assertTrue(userService.received.isEmpty() && userService.authReceived.isEmpty())
        assertEquals(200, send("GET", "/api/v1/me", mapOf("Cookie" to session)).statusCode())
    }

    @Test
    fun `로그인 세션이 없는 쓰기 요청은 정하지 않은 경로도 401이다`() {
        for (uri in listOf("/api/v1/me/keywords", "/logout", "/notifications")) {
            val response = send("POST", uri, mapOf("Cookie" to "$SESSION_COOKIE=unknown", "X-CSRF-TOKEN" to "t"))

            assertEquals(401, response.statusCode())
            assertTrue("LOGIN_REQUIRED" in response.body())
        }
    }

    @Test
    fun `로그아웃하면 refresh token을 폐기하고 세션과 쿠키를 지운다`() {
        val headers = loggedInHeaders()

        val response = send("POST", "/logout", headers)

        assertEquals(204, response.statusCode())
        assertTrue("Max-Age=0" in setCookie(response, SESSION_COOKIE))
        val revoke = userService.authReceived.last()
        assertEquals("/api/v1/internal/auth/logout", revoke.uri)
        assertEquals("""{"refreshToken":"refresh-1"}""", revoke.body)
        assertEquals(401, send("GET", "/api/v1/me", headers).statusCode())
    }

    @Test
    fun `refresh token을 폐기하지 못해도 세션을 지운다`() {
        val headers = loggedInHeaders()
        userService.failAuth(500, "X")

        assertEquals(204, send("POST", "/logout", headers).statusCode())

        assertEquals(401, send("GET", "/api/v1/me", headers).statusCode())
    }

    @Test
    fun `GET으로는 로그아웃하지 않는다`() {
        val session = login()

        assertEquals(404, send("GET", "/logout", mapOf("Cookie" to session)).statusCode())

        assertEquals(200, send("GET", "/api/v1/me", mapOf("Cookie" to session)).statusCode())
    }
}
