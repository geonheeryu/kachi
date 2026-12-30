package me.rgunny.kachi.gateway.adapter.inbound.web

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort

// 아무도 듣지 않는 포트(1번)
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["kachi.gateway.user-service-url=http://127.0.0.1:1", "kachi.gateway.service-token=t"]
)
class UserServiceDownTest {

    @LocalServerPort
    private var port: Int = 0

    @Test
    fun `서비스에 연결하지 못하면 502다`() {
        val request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port/oauth2/authorization/google")).build()

        val response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString())

        assertEquals(502, response.statusCode())
        assertTrue("UPSTREAM_UNAVAILABLE" in response.body())
    }
}
