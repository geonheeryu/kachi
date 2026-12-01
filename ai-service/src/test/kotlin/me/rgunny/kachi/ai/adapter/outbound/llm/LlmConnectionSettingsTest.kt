package me.rgunny.kachi.ai.adapter.outbound.llm

import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Duration
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 문자열 표현에 api key 값이 실리지 않는지 보는 테스트.
 */
@DisplayName("LlmConnectionSettings")
class LlmConnectionSettingsTest {

    @Test
    @DisplayName("toString은 api key 값을 싣지 않는다")
    fun toStringOmitsApiKey() {
        val settings = LlmConnectionSettings(
            baseUrl = "https://llm.example.com/v1",
            apiKey = "secret-api-key",
            connectTimeout = Duration.ofSeconds(2)
        )

        val text = settings.toString()

        assertFalse(text.contains("secret-api-key"))
        assertTrue(text.contains("https://llm.example.com/v1"))
    }

    @Test
    @DisplayName("문자열 템플릿에 넣어도 api key 값이 나오지 않는다")
    fun stringTemplateOmitsApiKey() {
        val settings = LlmConnectionSettings(
            baseUrl = "https://llm.example.com/v1",
            apiKey = "secret-api-key",
            connectTimeout = Duration.ofSeconds(2)
        )

        assertFalse("settings=$settings".contains("secret-api-key"))
    }
}
