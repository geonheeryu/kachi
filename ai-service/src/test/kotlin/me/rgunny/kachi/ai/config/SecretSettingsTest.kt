package me.rgunny.kachi.ai.config

import kotlin.test.assertFalse
import me.rgunny.kachi.ai.domain.llm.LlmProvider
import me.rgunny.kachi.ai.fixture.AiTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("비밀 값을 담은 설정의 문자열")
class SecretSettingsTest {

    @Test
    @DisplayName("LLM 제공자의 API 키가 제공자 설정과 전체 설정에 나오지 않는다")
    fun hideProviderApiKey() {
        val provider = AiTestFixture.providerProperties(apiKey = SECRET)
        val properties = AiTestFixture.llmProperties(
            providers = mapOf(LlmProvider.GROQ to provider, LlmProvider.MISTRAL to provider)
        )

        assertFalse(provider.toString().contains(SECRET))
        assertFalse(properties.toString().contains(SECRET))
    }

    private companion object {
        const val SECRET = "secret-value"
    }
}
