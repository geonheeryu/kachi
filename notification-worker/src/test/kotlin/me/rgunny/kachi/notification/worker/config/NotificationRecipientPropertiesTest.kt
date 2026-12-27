package me.rgunny.kachi.notification.worker.config

import me.rgunny.kachi.notification.worker.support.CapturingJsonExchangeFunction
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

@DisplayName("NotificationRecipientProperties")
class NotificationRecipientPropertiesTest {

    @Test
    @DisplayName("유효한 값으로 만들어진다")
    fun valid() {
        val properties = properties()

        assertEquals(Duration.ofMinutes(5), properties.cacheTtl)
        assertEquals("http://localhost:8080", properties.userService.baseUrl)
    }

    @Test
    @DisplayName("user-service base-url이 비어 있으면 거부한다")
    fun rejectBlankBaseUrl() {
        val exception = assertFailsWith<IllegalArgumentException> { properties(baseUrl = " ") }

        assertEquals(NotificationRecipientProperties.NO_USER_SERVICE_BASE_URL_MESSAGE, exception.message)
    }

    @Test
    @DisplayName("서비스 토큰이 비어 있으면 거부한다")
    fun rejectBlankToken() {
        val exception = assertFailsWith<IllegalArgumentException> { properties(token = " ") }

        assertEquals(NotificationRecipientProperties.NO_USER_SERVICE_TOKEN_MESSAGE, exception.message)
    }

    @Test
    @DisplayName("설정을 문자열로 바꿔도 서비스 토큰이 드러나지 않는다")
    fun hideToken() {
        assertFalse(TOKEN in properties().toString())
    }

    @Test
    @DisplayName("user-service로 보내는 모든 요청에 서비스 토큰을 싣는다")
    fun sendToken() {
        val exchange = CapturingJsonExchangeFunction("{}")
        val webClient = NotificationRecipientConfig().recipientWebClient(properties())
            .mutate().exchangeFunction(exchange).build()

        webClient.get().uri("/any").retrieve().toBodilessEntity().block()

        assertEquals(listOf(TOKEN), exchange.request.headers()["X-Internal-Token"])
    }

    @Test
    @DisplayName("cache-ttl이 양수가 아니면 거부한다")
    fun rejectNonPositiveCacheTtl() {
        assertFailsWith<IllegalArgumentException> { properties(cacheTtl = Duration.ZERO) }
    }

    @Test
    @DisplayName("user-service timeout이 양수가 아니면 거부한다")
    fun rejectNonPositiveTimeout() {
        assertFailsWith<IllegalArgumentException> { properties(timeout = Duration.ofSeconds(-1)) }
    }

    @Test
    @DisplayName("channel-binding-path에 {userId}와 {channel}이 없으면 거부한다")
    fun rejectPathWithoutPlaceholders() {
        assertFailsWith<IllegalArgumentException> { properties(channelBindingPath = "/api/v1/internal/users/{userId}/channel-bindings") }
        assertFailsWith<IllegalArgumentException> { properties(channelBindingPath = "/api/v1/internal/channel-bindings/{channel}") }
    }

    @Test
    @DisplayName("max-in-memory-size가 양수가 아니면 거부한다")
    fun rejectNonPositiveMaxInMemorySize() {
        assertFailsWith<IllegalArgumentException> { properties(maxInMemorySize = 0) }
    }

    private fun properties(
        cacheTtl: Duration = Duration.ofMinutes(5),
        baseUrl: String = "http://localhost:8080",
        token: String = TOKEN,
        channelBindingPath: String = "/api/v1/internal/users/{userId}/channel-bindings/{channel}",
        timeout: Duration = Duration.ofSeconds(3),
        maxInMemorySize: Int = 256 * 1024,
    ): NotificationRecipientProperties {
        return NotificationRecipientProperties(
            cacheTtl = cacheTtl,
            userService = NotificationRecipientProperties.UserService(
                baseUrl = baseUrl,
                token = token,
                channelBindingPath = channelBindingPath,
                timeout = timeout,
                maxInMemorySize = maxInMemorySize,
            ),
        )
    }

    private companion object {
        const val TOKEN = "service-token"
    }
}
