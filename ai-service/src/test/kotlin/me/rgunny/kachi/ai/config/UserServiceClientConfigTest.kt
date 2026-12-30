package me.rgunny.kachi.ai.config

import me.rgunny.kachi.ai.support.CapturingExchangeFunction
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@DisplayName("UserServiceClientConfig")
class UserServiceClientConfigTest {

    @Test
    @DisplayName("user-service로 보내는 모든 요청에 서비스 토큰을 싣는다")
    fun sendToken() {
        val exchange = CapturingExchangeFunction("{}")
        val webClient = UserServiceClientConfig().userServiceWebClient(properties())
            .mutate().exchangeFunction(exchange).build()

        webClient.get().uri("/any").retrieve().toBodilessEntity().block()

        assertEquals(listOf(TOKEN), exchange.request.headers()["X-Internal-Token"])
    }

    @ParameterizedTest
    @ValueSource(strings = ["", " "])
    @DisplayName("user-service의 주소가 비어 있으면 거부한다")
    fun rejectBlankBaseUrl(baseUrl: String) {
        val exception = assertFailsWith<IllegalArgumentException> { properties(baseUrl = baseUrl) }

        assertEquals(UserServiceKeywordProperties.NO_BASE_URL_MESSAGE, exception.message)
    }

    @ParameterizedTest
    @ValueSource(strings = ["", " "])
    @DisplayName("서비스 토큰이 비어 있으면 거부한다")
    fun rejectBlankToken(token: String) {
        val exception = assertFailsWith<IllegalArgumentException> { properties(token = token) }

        assertEquals(UserServiceKeywordProperties.NO_TOKEN_MESSAGE, exception.message)
    }

    @Test
    @DisplayName("설정을 문자열로 바꿔도 서비스 토큰이 드러나지 않는다")
    fun hideToken() {
        assertFalse(TOKEN in properties().toString())
    }

    private fun properties(
        baseUrl: String = "http://user-service-test",
        token: String = TOKEN
    ): UserServiceKeywordProperties {
        return UserServiceKeywordProperties(
            baseUrl = baseUrl,
            token = token,
            activeKeywordsPath = "/api/v1/internal/keywords/active",
            timeout = Duration.ofSeconds(3),
            maxInMemorySize = 262144
        )
    }

    private companion object {
        const val TOKEN = "service-token"
    }
}
