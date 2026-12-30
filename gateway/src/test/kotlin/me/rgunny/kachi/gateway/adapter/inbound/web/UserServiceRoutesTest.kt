package me.rgunny.kachi.gateway.adapter.inbound.web

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.CountDownLatch
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["spring.http.clients.read-timeout=500ms"]
)
class UserServiceRoutesTest {

    @LocalServerPort
    private var port: Int = 0

    @BeforeEach
    fun setUp() {
        userService.reset()
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "GET /api/v1/me",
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

        val response = send(method, uri)

        assertEquals(200, response.statusCode())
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
            "GET /actuator/health",
            "GET /actuator/prometheus",
            "GET /api/v1.0/me",
            "GET /api/1/me",
            "DELETE /api/v1/me",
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

        val response = send(method, uri)

        assertEquals(404, response.statusCode())
        assertEquals(emptyList(), userService.received)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "GET /api/v1/me/",
            "GET //api/v1/me",
            "GET /API/v1/me",
            "GET /api/v1/me/../internal/keywords/active",
            "PATCH /api/v1/me/keywords/..%2F..%2Finternal",
            "PATCH /api/v1/me/keywords/%2e%2e"
        ]
    )
    fun `정한 경로를 다르게 적은 요청은 어디로도 전달하지 않는다`(request: String) {
        val (method, uri) = request.split(" ")

        val response = send(method, uri)

        assertTrue(response.statusCode() in 400..499, "status=${response.statusCode()}")
        assertEquals(emptyList(), userService.received)
    }

    @Test
    fun `요청 본문과 응답 상태를 그대로 전한다`() {
        userService.status = 409

        val response = send("POST", "/api/v1/me/keywords", body = """{"name":"환율"}""")

        assertEquals(409, response.statusCode())
        val received = userService.received.single()
        assertEquals("""{"name":"환율"}""", received.body)
        assertTrue(received.headers.getValue("content-type").single().startsWith("application/json"))
    }

    @Test
    fun `브라우저가 넣은 인증 header와 쿠키를 서비스로 넘기지 않는다`() {
        send(
            "GET",
            "/api/v1/me",
            headers = mapOf(
                "Authorization" to "Bearer stolen",
                "X-Internal-Token" to "forged",
                "X-Forwarded-For" to "1.2.3.4",
                "X-Forwarded-Host" to "evil.example",
                "Forwarded" to "host=evil.example",
                "Cookie" to "session=s; oauth2_authorization_request=r"
            )
        )

        val headers = userService.received.single().headers
        assertFalse("authorization" in headers)
        assertFalse("x-internal-token" in headers)
        assertFalse("cookie" in headers)
        assertFalse(headers.values.flatten().any { "1.2.3.4" in it || "evil" in it }, "$headers")
    }

    @Test
    fun `소셜 로그인에는 로그인 요청 쿠키만 넘긴다`() {
        send(
            "GET",
            "/login/oauth2/code/google",
            headers = mapOf("Cookie" to "session=s; oauth2_authorization_request=signed.value")
        )

        assertEquals(
            listOf("oauth2_authorization_request=signed.value"),
            userService.received.single().headers["cookie"]
        )
    }

    @Test
    fun `소셜 로그인의 redirect와 쿠키를 브라우저로 넘긴다`() {
        userService.status = 302
        userService.responseHeaders = mapOf(
            "Location" to "https://accounts.google.com/o/oauth2/v2/auth?state=s",
            "Set-Cookie" to "oauth2_authorization_request=signed; HttpOnly"
        )

        val response = send("GET", "/oauth2/authorization/google")

        assertEquals(302, response.statusCode())
        assertEquals(
            "https://accounts.google.com/o/oauth2/v2/auth?state=s",
            response.headers().firstValue("Location").get()
        )
        assertEquals(
            "oauth2_authorization_request=signed; HttpOnly",
            response.headers().firstValue("Set-Cookie").get()
        )
    }

    @Test
    fun `서비스가 제한 시간 안에 답하지 않으면 다시 보내지 않고 504로 답한다`() {
        val gate = CountDownLatch(1)
        userService.responseGate = gate

        val response = send("POST", "/api/v1/me/keywords", body = """{"name":"환율"}""")
        gate.countDown()

        assertEquals(504, response.statusCode())
        assertEquals(1, userService.received.size)
        assertTrue("UPSTREAM_UNAVAILABLE" in response.body())
    }

    private fun send(
        method: String,
        uri: String,
        headers: Map<String, String> = emptyMap(),
        body: String? = null
    ): HttpResponse<String> {
        val publisher = body?.let(HttpRequest.BodyPublishers::ofString) ?: HttpRequest.BodyPublishers.noBody()
        val request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port$uri")).method(method, publisher)
        headers.forEach(request::header)
        if (body != null) {
            request.header("Content-Type", "application/json")
        }

        return client.send(request.build(), HttpResponse.BodyHandlers.ofString())
    }

    companion object {

        private const val ID = "0198f2a1-7c3e-7a10-9d2b-3f4c5d6e7f80"
        private val client = HttpClient.newHttpClient()
        private val userService = FakeUserService()

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("kachi.gateway.user-service-url", userService::url)
        }
    }
}
