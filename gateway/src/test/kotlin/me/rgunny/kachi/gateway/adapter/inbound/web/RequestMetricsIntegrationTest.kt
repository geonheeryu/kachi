package me.rgunny.kachi.gateway.adapter.inbound.web

import io.micrometer.core.instrument.MeterRegistry
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rgunny.kachi.gateway.support.FinishedRequests
import me.rgunny.kachi.gateway.support.FinishedRequestsConfig
import me.rgunny.kachi.gateway.support.GatewayIntegrationTest
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.annotation.Import

@Import(FinishedRequestsConfig::class)
class RequestMetricsIntegrationTest : GatewayIntegrationTest() {

    @Autowired
    private lateinit var finishedRequests: FinishedRequests

    @Autowired
    private lateinit var meterRegistry: MeterRegistry

    @Test
    fun `지표의 tag에 로그인 코드와 키워드의 식별자, 받은 주소가 없다`() {
        val headers = loggedInHeaders()
        send("PATCH", "/api/v1/me/keywords/$ID", headers, "{}")
        send("GET", "/unknown/$ID", headers)

        val tags = finishedRequests.await(count = 5)

        val uris = tags.map { it.getValue("uri") }
        assertTrue(uris.any { it.startsWith("/api/v1/me/keywords/{id") }, "$uris")
        val values = tags.flatMap { it.values } + meterRegistry.meters.flatMap { meter -> meter.id.tags.map { it.value } }
        assertEquals(emptyList(), values.filter { value -> value == "login-code" || listOf(ID, "code=", "unknown/").any { it in value } })
    }

    @Test
    fun `서비스를 호출한 주소를 싣는 지표는 만들지 않는다`() {
        login()
        finishedRequests.await(count = 2)

        assertEquals(emptyList(), meterRegistry.meters.map { it.id.name }.filter { it.startsWith("http.client.requests") })
    }

    private companion object {
        const val ID = "0198f2a1-7c3e-7a10-9d2b-3f4c5d6e7f80"
    }
}
