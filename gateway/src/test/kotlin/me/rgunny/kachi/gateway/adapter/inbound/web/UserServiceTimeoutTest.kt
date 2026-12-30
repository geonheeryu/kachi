package me.rgunny.kachi.gateway.adapter.inbound.web

import java.util.concurrent.CountDownLatch
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.gateway.support.GatewayTest
import org.junit.jupiter.api.Test
import org.springframework.test.context.TestPropertySource

@TestPropertySource(properties = ["spring.http.clients.read-timeout=3s"])
class UserServiceTimeoutTest : GatewayTest() {

    @Test
    fun `서비스가 제한 시간 안에 답하지 않으면 다시 보내지 않고 504로 답한다`() {
        val headers = loggedInHeaders()
        val gate = CountDownLatch(1)
        userService.responseGate = gate

        val response = send("POST", "/api/v1/me/keywords", headers, """{"name":"환율"}""")
        gate.countDown()

        assertEquals(504, response.statusCode())
        assertEquals(1, userService.received.size)
        assertTrue("UPSTREAM_UNAVAILABLE" in response.body())
    }
}
