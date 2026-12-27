package me.rgunny.kachi.notification.routing.config

import me.rgunny.kachi.notification.routing.support.CapturingExchangeFunction
import me.rgunny.kachi.notification.routing.support.RoutingTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

@DisplayName("NotificationRoutingConfig")
class NotificationRoutingConfigTest {

    @Test
    @DisplayName("user-service로 보내는 모든 요청에 서비스 토큰을 싣는다")
    fun sendToken() {
        val exchange = CapturingExchangeFunction("{}")
        val webClient = NotificationRoutingConfig().userServiceWebClient(RoutingTestFixture.properties(token = "service-token"))
            .mutate().exchangeFunction(exchange).build()

        webClient.get().uri("/any").retrieve().toBodilessEntity().block()

        assertEquals(listOf("service-token"), exchange.request.headers()["X-Internal-Token"])
    }
}
