package me.rgunny.kachi.gateway.adapter.inbound.web

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import me.rgunny.kachi.gateway.support.FakeNotificationService
import me.rgunny.kachi.gateway.support.GatewayIntegrationTest
import org.junit.jupiter.api.Test

class NotificationServiceRoutesIntegrationTest : GatewayIntegrationTest() {

    @Test
    fun `받은 알림 조회는 세션의 access token을 넣어 notification-service로만 전달한다`() {
        val session = login()

        val response = send(
            "GET",
            RECEIVED,
            mapOf("Cookie" to session, "Authorization" to "Bearer stolen", "X-Internal-Token" to "forged")
        )

        assertEquals(200, response.statusCode())
        assertEquals(FakeNotificationService.BODY, response.body())
        val received = notificationService.received.single()
        assertEquals("GET" to RECEIVED, received.method to received.uri)
        assertEquals(listOf("Bearer access-1"), received.headers["authorization"])
        assertFalse("cookie" in received.headers)
        assertFalse("x-internal-token" in received.headers)
        assertEquals(emptyList(), userService.received)
    }

    @Test
    fun `로그인하지 않으면 401이고 전달하지 않는다`() {
        val response = send("GET", RECEIVED)

        assertEquals(401, response.statusCode())
        assertTrue("LOGIN_REQUIRED" in response.body())
        assertEquals(emptyList(), notificationService.received)
    }

    private companion object {
        const val RECEIVED = "/api/v1/me/notifications?size=20&cursor=MjAyNi0wNy0xM1Q-_w"
    }
}
