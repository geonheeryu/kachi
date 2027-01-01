package me.rgunny.kachi.gateway.adapter.inbound.web

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.gateway.support.RedisTestContainersConfig
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.context.annotation.Import

// 아무도 듣지 않는 포트(1번)
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = [
        "kachi.gateway.user-service-url=http://127.0.0.1:1",
        "kachi.gateway.notification-service-url=http://127.0.0.1:1",
        "kachi.gateway.service-token=t"
    ]
)
@Import(RedisTestContainersConfig::class)
class UserServiceDownIntegrationTest {

    @LocalServerPort
    private var port: Int = 0

    @ParameterizedTest
    @ValueSource(strings = ["/oauth2/authorization/google", "/login/oauth2/code/google?code=c&state=s"])
    fun `서비스에 연결하지 못하면 502다`(uri: String) {
        val response = get(uri)

        assertEquals(502, response.statusCode())
        assertTrue("UPSTREAM_UNAVAILABLE" in response.body())
    }

    @Test
    fun `로그인 코드를 교환할 서비스에 연결하지 못하면 로그인 화면으로 보낸다`() {
        val response = get("/login/callback?code=c", "Cookie" to "__Host-Http-login=key")

        assertEquals("/login?error=login_failed", response.headers().firstValue("Location").get())
    }

    private fun get(uri: String, vararg headers: Pair<String, String>): HttpResponse<String> {
        val request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port$uri"))
        headers.forEach { (name, value) -> request.header(name, value) }

        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString())
    }
}
