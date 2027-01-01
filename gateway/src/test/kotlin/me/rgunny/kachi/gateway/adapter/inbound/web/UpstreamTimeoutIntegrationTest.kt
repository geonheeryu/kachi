package me.rgunny.kachi.gateway.adapter.inbound.web

import java.util.concurrent.CountDownLatch
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.gateway.support.GatewayIntegrationTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.test.context.TestPropertySource

@TestPropertySource(properties = ["spring.http.clients.read-timeout=3s"])
class UpstreamTimeoutIntegrationTest : GatewayIntegrationTest() {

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

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `받은 알림 조회가 제한 시간 안에 답하지 않아도 504로 답하고 로그에 route를 남긴다`(output: CapturedOutput) {
        val headers = loggedInHeaders()
        val gate = CountDownLatch(1)
        notificationService.responseGate = gate

        val response = send("GET", "/api/v1/me/notifications", headers)
        gate.countDown()

        assertEquals(504, response.statusCode())
        assertTrue("UPSTREAM_UNAVAILABLE" in response.body())
        assertTrue("route=received-notification, method=GET, status=504, exception=ResourceAccessException" in output.out)
    }

    @Test
    fun `인증 API가 답하지 않으면 로그인은 실패하고 로그아웃은 끝난다`() {
        val headers = loggedInHeaders()
        val gate = CountDownLatch(1)
        userService.authResponseGate = gate

        val login = send("GET", "/login/callback?code=c", mapOf("Cookie" to "$BROWSER_KEY_COOKIE=key"))
        val logout = send("POST", "/logout", headers)
        gate.countDown()

        assertEquals("/login?error=login_failed", login.headers().firstValue("Location").get())
        assertEquals(204, logout.statusCode())
        assertEquals(401, send("GET", "/api/v1/me", headers).statusCode())
    }
}
