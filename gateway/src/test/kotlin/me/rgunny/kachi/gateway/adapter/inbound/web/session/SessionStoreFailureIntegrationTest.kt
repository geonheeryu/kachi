package me.rgunny.kachi.gateway.adapter.inbound.web.session

import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.gateway.support.GatewayIntegrationTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertTimeout
import org.springframework.beans.factory.annotation.Autowired
import org.testcontainers.containers.GenericContainer

class SessionStoreFailureIntegrationTest : GatewayIntegrationTest() {

    @Autowired
    private lateinit var redis: GenericContainer<*>

    @Test
    fun `Redis가 답하지 않으면 제한 시간 뒤에 503이고 서비스로 전달하지 않는다`() {
        val headers = loggedInHeaders()

        redis.dockerClient.pauseContainerCmd(redis.containerId).exec()
        try {
            for (request in listOf("GET /api/v1/me", "POST /api/v1/me/keywords", "GET /csrf", "POST /logout")) {
                val (method, uri) = request.split(" ")
                val response = assertTimeout(Duration.ofSeconds(10), request) { send(method, uri, headers) }

                assertEquals(503, response.statusCode(), request)
                assertTrue("SESSION_UNAVAILABLE" in response.body(), request)
            }
            assertEquals(302, send("GET", "/oauth2/authorization/google").statusCode())
        } finally {
            redis.dockerClient.unpauseContainerCmd(redis.containerId).exec()
        }

        assertEquals(listOf("/oauth2/authorization/google"), userService.received.map { it.uri })
    }

    @Test
    fun `처리하는 사이에 로그아웃한 요청은 401이다`() {
        val headers = loggedInHeaders()
        val gate = CountDownLatch(1)
        userService.responseGate = gate
        val request = CompletableFuture.supplyAsync { send("GET", "/api/v1/me", headers) }
        assertTrue(userService.awaitReceived())

        assertEquals(204, send("POST", "/logout", headers).statusCode())
        gate.countDown()

        val response = request.get(10, TimeUnit.SECONDS)
        assertEquals(401, response.statusCode())
        assertTrue("LOGIN_REQUIRED" in response.body())
        assertEquals(401, send("GET", "/api/v1/me", headers).statusCode())
    }
}
