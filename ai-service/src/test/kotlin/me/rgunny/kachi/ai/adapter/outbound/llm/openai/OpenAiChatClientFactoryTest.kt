package me.rgunny.kachi.ai.adapter.outbound.llm.openai

import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.adapter.outbound.llm.LlmCompletionRequest
import me.rgunny.kachi.ai.adapter.outbound.llm.LlmConnectionSettings
import me.rgunny.kachi.ai.application.exception.LlmProviderException
import me.rgunny.kachi.ai.domain.llm.LlmFailureCode
import me.rgunny.kachi.ai.domain.llm.LlmModel
import me.rgunny.kachi.ai.domain.llm.LlmUse
import me.rgunny.kachi.ai.support.TestStubResponse
import me.rgunny.kachi.ai.support.TestStubServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/**
 * factory가 만든 client가 제공자의 연결 값과 모델의 응답 timeout을 갖는지 HTTP stub 서버로 보는 테스트.
 */
@DisplayName("OpenAiChatClientFactory")
class OpenAiChatClientFactoryTest {

    private val server = TestStubServer()

    @AfterEach
    fun close() {
        server.close()
    }

    @Test
    @DisplayName("같은 factory가 만든 client는 모델마다 자기 응답 timeout을 갖는다")
    fun responseTimeoutPerModel() = runBlocking {
        server.respond(PATH, completion(delay = Duration.ofMillis(600)))
        val factory = factoryOf(apiKey = "api-key")
        val impatient = factory.create(LlmModel.GROQ_QWEN3_27B, responseTimeout = Duration.ofMillis(150))
        val patient = factory.create(LlmModel.MISTRAL_SMALL_2603, responseTimeout = Duration.ofSeconds(5))

        val exception = assertFailsWith<LlmProviderException> { impatient.complete(REQUEST) }
        val completion = patient.complete(REQUEST)

        assertEquals(LlmFailureCode.LLM_TIMEOUT, exception.failure.code)
        assertEquals("{}", completion.text)
    }

    @Test
    @DisplayName("api key가 있으면 client의 요청에 Bearer 헤더가 실린다")
    fun bearerHeader() = runBlocking {
        server.respond(PATH, completion())
        val client = factoryOf(apiKey = "api-key").create(LlmModel.GROQ_QWEN3_27B, responseTimeout = TIMEOUT)

        client.complete(REQUEST)

        assertEquals("Bearer api-key", server.requestHeaders.single()["authorization"])
    }

    @Test
    @DisplayName("api key가 없으면 client의 요청에 Authorization 헤더가 없다")
    fun noBearerHeaderWithoutApiKey() = runBlocking {
        server.respond(PATH, completion())
        val client = factoryOf(apiKey = "").create(LlmModel.OLLAMA_QWEN3_9B, responseTimeout = TIMEOUT)

        client.complete(REQUEST)

        assertFalse(server.requestHeaders.single().containsKey("authorization"))
    }

    private fun factoryOf(apiKey: String): OpenAiChatClientFactory {
        return OpenAiChatClientFactory(
            LlmConnectionSettings(baseUrl = server.baseUrl, apiKey = apiKey, connectTimeout = Duration.ofSeconds(2))
        )
    }

    private fun completion(delay: Duration = Duration.ZERO): TestStubResponse {
        return TestStubResponse(
            statusCode = 200,
            body = """{"model":"test-model","choices":[{"message":{"content":"{}"}}]}""",
            delay = delay
        )
    }

    private companion object {
        const val PATH = OpenAiChatClient.CHAT_COMPLETIONS_PATH
        val TIMEOUT: Duration = Duration.ofSeconds(5)
        val REQUEST = LlmCompletionRequest(use = LlmUse.STORY_SUMMARY, system = "system", user = "{}", maxOutputTokens = 16)
    }
}
