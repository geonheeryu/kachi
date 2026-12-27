package me.rgunny.kachi.notification.worker.config

import me.rgunny.kachi.notification.worker.support.CapturingJsonExchangeFunction
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Duration
import kotlin.test.assertEquals

@DisplayName("NotificationRecipientConfig")
class NotificationRecipientConfigTest {

    @Test
    @DisplayName("user-service로 보내는 모든 요청에 서비스 토큰을 싣는다")
    fun sendToken() {
        val exchange = CapturingJsonExchangeFunction("{}")
        val webClient = NotificationRecipientConfig().recipientWebClient(properties())
            .mutate().exchangeFunction(exchange).build()

        webClient.get().uri("/any").retrieve().toBodilessEntity().block()

        assertEquals(listOf(TOKEN), exchange.request.headers()["X-Internal-Token"])
    }

    private fun properties(): NotificationRecipientProperties {
        return NotificationRecipientProperties(
            cacheTtl = Duration.ofMinutes(5),
            userService = NotificationRecipientProperties.UserService(
                baseUrl = "http://user-service-test",
                token = TOKEN,
                channelBindingPath = "/api/v1/internal/users/{userId}/channel-bindings/{channel}",
                timeout = Duration.ofSeconds(3),
                maxInMemorySize = 256 * 1024,
            ),
        )
    }

    private companion object {
        const val TOKEN = "service-token"
    }
}
