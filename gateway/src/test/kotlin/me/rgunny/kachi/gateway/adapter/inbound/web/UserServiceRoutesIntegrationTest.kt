package me.rgunny.kachi.gateway.adapter.inbound.web

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import me.rgunny.kachi.gateway.support.FakeUserService
import me.rgunny.kachi.gateway.support.GatewayIntegrationTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class UserServiceRoutesIntegrationTest : GatewayIntegrationTest() {

    @ParameterizedTest
    @ValueSource(
        strings = [
            "GET /api/v1/me",
            "DELETE /api/v1/me",
            "GET /api/v1/me/keywords",
            "POST /api/v1/me/keywords",
            "PATCH /api/v1/me/keywords/$ID",
            "DELETE /api/v1/me/keywords/$ID",
            "GET /api/v1/me/channel-bindings",
            "PUT /api/v1/me/channel-bindings/SLACK",
            "DELETE /api/v1/me/channel-bindings/DISCORD",
            "GET /oauth2/authorization/google",
            "GET /login/oauth2/code/naver?code=a%2Fb&state=c%3D"
        ]
    )
    fun `정해 둔 경로와 method는 받은 그대로 전달한다`(request: String) {
        val (method, uri) = request.split(" ")
        val headers = loggedInHeaders()

        val response = send(method, uri, headers)

        assertEquals(if ("oauth2" in uri) 302 else 200, response.statusCode())
        assertEquals(FakeUserService.BODY, response.body())
        assertEquals(listOf(method to uri), userService.received.map { it.method to it.uri })
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "GET /api/v1/internal/keywords/active",
            "GET /api/1/internal/keywords/active",
            "GET /api/v1.0/internal/keywords/active",
            "POST /api/v1/internal/auth/login-codes/exchange",
            "POST /api/v1/internal/auth/token/refresh",
            "POST /api/v1/internal/auth/logout",
            "POST /api/v1/auth/token/refresh",
            "POST /api/v1/auth/logout",
            "POST /api/v1/admin/auth/login",
            "GET /admin/notifications",
            "POST /notifications",
            "POST /api/v1/notifications",
            "GET /api/v1/admin/notifications",
            "POST /api/v1/admin/notifications/$ID/resend",
            "POST /api/v1/me/notifications",
            "GET /api/v1/me/notifications/$ID",
            "GET /api/1/me/notifications",
            "GET /api/v1.0/me/notifications",
            "GET /actuator/health",
            "GET /actuator/prometheus",
            "GET /api/v1.0/me",
            "GET /api/1/me",
            "PUT /api/v1/me",
            "PUT /api/v1/me/channel-bindings/TELEGRAM",
            "HEAD /api/v1/me/keywords/$ID",
            "POST /api/v1/users",
            "GET /oauth2/authorization/unknown",
            "GET /.well-known/jwks.json"
        ]
    )
    fun `정하지 않은 경로는 404이고 어디로도 전달하지 않는다`(request: String) {
        val (method, uri) = request.split(" ")
        val headers = loggedInHeaders()

        val response = send(method, uri, headers)

        assertEquals(404, response.statusCode())
        assertEquals(emptyList(), userService.received)
        assertEquals(emptyList(), notificationService.received)
    }

    @Test
    fun `로그인하지 않아도 정하지 않은 경로를 읽으면 404다`() {
        for (uri in listOf("/api/v1/internal/keywords/active", "/notifications", "/actuator/health")) {
            assertEquals(404, send("GET", uri).statusCode(), uri)
        }
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "GET /api/v1/me/",
            "GET //api/v1/me",
            "GET /API/v1/me",
            "GET /api/v1/me/../internal/keywords/active",
            "PATCH /api/v1/me/keywords/..%2F..%2Finternal",
            "PATCH /api/v1/me/keywords/%2e%2e",
            "GET /api/v1/me/notifications/../../admin/notifications",
            "GET /api/v1/me/notifications/"
        ]
    )
    fun `정한 경로를 다르게 적은 요청은 어디로도 전달하지 않는다`(request: String) {
        val (method, uri) = request.split(" ")
        val headers = loggedInHeaders()

        val response = send(method, uri, headers)

        assertTrue(response.statusCode() in 400..499, "status=${response.statusCode()}")
        assertEquals(emptyList(), userService.received)
        assertEquals(emptyList(), notificationService.received)
    }

    @Test
    fun `요청 본문과 응답 상태를 그대로 전한다`() {
        userService.status = 409

        val response = send("POST", "/api/v1/me/keywords", loggedInHeaders(), """{"name":"환율"}""")

        assertEquals(409, response.statusCode())
        val received = userService.received.single()
        assertEquals("""{"name":"환율"}""", received.body)
        assertTrue(received.headers.getValue("content-type").single().startsWith("application/json"))
    }

    @Test
    fun `브라우저가 넣은 인증 header와 쿠키를 서비스로 넘기지 않는다`() {
        val session = login()

        send(
            "GET",
            "/api/v1/me",
            headers = mapOf(
                "Authorization" to "Bearer stolen",
                "X-Internal-Token" to "forged",
                "X-Forwarded-For" to "1.2.3.4",
                "X-Forwarded-Host" to "evil.example",
                "Forwarded" to "host=evil.example",
                "Cookie" to "$session; __Host-Http-oauth2-request=r"
            )
        )

        val headers = userService.received.single().headers
        assertEquals(listOf("Bearer access-1"), headers["authorization"])
        assertFalse("x-internal-token" in headers)
        assertFalse("cookie" in headers)
        assertFalse(headers.keys.any { it.startsWith("x-forwarded") || it == "forwarded" }, "$headers")
        assertFalse(headers.values.flatten().any { "1.2.3.4" in it || "evil" in it }, "$headers")
    }

    @Test
    fun `소셜 로그인에는 로그인 요청 쿠키만 넘긴다`() {
        send(
            "GET",
            "/login/oauth2/code/google",
            headers = mapOf("Cookie" to "session=s; __Host-Http-oauth2-request=signed.value")
        )

        assertEquals(
            listOf("__Host-Http-oauth2-request=signed.value"),
            userService.received.single().headers["cookie"]
        )
    }

    @Test
    fun `소셜 로그인의 redirect와 쿠키를 브라우저로 넘긴다`() {
        userService.responseHeaders = mapOf(
            "Location" to "https://accounts.google.com/o/oauth2/v2/auth?state=s",
            "Set-Cookie" to "__Host-Http-oauth2-request=signed; HttpOnly"
        )

        val response = send("GET", "/oauth2/authorization/google")

        assertEquals(302, response.statusCode())
        assertEquals(
            "https://accounts.google.com/o/oauth2/v2/auth?state=s",
            response.headers().firstValue("Location").get()
        )
        assertEquals(
            "__Host-Http-oauth2-request=signed; HttpOnly",
            response.headers().firstValue("Set-Cookie").get()
        )
    }

    companion object {
        private const val ID = "0198f2a1-7c3e-7a10-9d2b-3f4c5d6e7f80"
    }
}
