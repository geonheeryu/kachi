package me.rgunny.kachi.gateway.adapter.inbound.web

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.CountDownLatch
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.gateway.support.FakeUserService
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["spring.http.clients.read-timeout=500ms"]
)
class UserServiceTimeoutTest {

    @LocalServerPort
    private var port: Int = 0

    @Test
    fun `서비스가 제한 시간 안에 답하지 않으면 다시 보내지 않고 504로 답한다`() {
        val gate = CountDownLatch(1)
        userService.responseGate = gate
        val request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port/api/v1/me/keywords"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("""{"name":"환율"}"""))
            .build()

        val response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString())
        gate.countDown()

        assertEquals(504, response.statusCode())
        assertEquals(1, userService.received.size)
        assertTrue("UPSTREAM_UNAVAILABLE" in response.body())
    }

    companion object {

        private val userService = FakeUserService()

        @JvmStatic
        @DynamicPropertySource
        fun properties(registry: DynamicPropertyRegistry) {
            registry.add("kachi.gateway.user-service-url", userService::url)
        }
    }
}
