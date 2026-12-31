package me.rgunny.kachi.ai.adapter.outbound.llm.openai

import io.netty.handler.timeout.ReadTimeoutException
import kotlinx.coroutines.runBlocking
import me.rgunny.kachi.ai.adapter.outbound.llm.LlmCompletionRequest
import me.rgunny.kachi.ai.adapter.outbound.llm.PromptingLlmModel
import me.rgunny.kachi.ai.application.exception.LlmProviderException
import me.rgunny.kachi.ai.domain.keyword.AiKeyword
import me.rgunny.kachi.ai.domain.llm.KeywordExpansionPrompt
import me.rgunny.kachi.ai.domain.llm.LlmFailureAttribution
import me.rgunny.kachi.ai.domain.llm.LlmFailureCode
import me.rgunny.kachi.ai.domain.llm.LlmModel
import me.rgunny.kachi.ai.domain.llm.LlmProvider
import me.rgunny.kachi.ai.domain.llm.StorySummaryPrompt
import me.rgunny.kachi.ai.domain.llm.LlmUse
import me.rgunny.kachi.ai.domain.summary.NewsSummarySentiment
import me.rgunny.kachi.ai.fixture.AiTestFixture
import me.rgunny.kachi.ai.support.CapturingExchangeFunction
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.web.reactive.function.client.ClientResponse
import org.springframework.web.reactive.function.client.ExchangeFunction
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.WebClientRequestException
import reactor.core.publisher.Mono
import tools.jackson.databind.json.JsonMapper
import java.net.URI
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 요청 본문과 HTTP status·예외의 실패 분류를 [CapturingExchangeFunction]으로 보는 테스트.
 */
@DisplayName("OpenAiChatClient")
class OpenAiChatClientTest {

    @Test
    @DisplayName("요청을 system·user 메시지와 max_tokens로 옮겨 chat completions 경로로 보낸다")
    fun sendChatCompletionRequest() = runBlocking {
        val exchange = CapturingExchangeFunction(completionResponse())

        clientOf(exchange).complete(REQUEST)

        assertEquals("/v1/chat/completions", exchange.request.url().path)
        assertEquals(HttpMethod.POST, exchange.request.method())
        assertEquals(MODEL.code, exchange.sentBody.path("model").asString())
        val messages = exchange.sentBody.path("messages")
        assertEquals(2, messages.size())
        assertEquals("system", messages.get(0).path("role").asString())
        assertEquals("system prompt", messages.get(0).path("content").asString())
        assertEquals("user", messages.get(1).path("role").asString())
        assertEquals("""{"keyword":"NVIDIA"}""", messages.get(1).path("content").asString())
        assertEquals(64, exchange.sentBody.path("max_tokens").asInt())
    }

    @Test
    @DisplayName("응답의 content·모델 이름·token 사용량을 돌려준다")
    fun returnCompletion() = runBlocking {
        val client = clientOf(
            CapturingExchangeFunction(
                """
                {
                  "model": "served-model",
                  "choices": [{"message": {"content": "{\"keywords\":[\"GPU\"]}"}}],
                  "usage": {"prompt_tokens": 12, "completion_tokens": 8}
                }
                """.trimIndent()
            )
        )

        val completion = client.complete(REQUEST)

        assertEquals("""{"keywords":["GPU"]}""", completion.text)
        assertEquals("served-model", completion.servedModel)
        assertEquals(12, completion.usage.inputTokens)
        assertEquals(8, completion.usage.outputTokens)
        assertTrue(completion.usageReported)
    }

    @ParameterizedTest
    @CsvSource(value = ["{}| 0| 0", "{\"prompt_tokens\":12}| 12| 0", "{\"completion_tokens\":8}| 0| 8", "null| 0| 0"], delimiter = '|')
    @DisplayName("응답이 token 수를 하나라도 보고하지 않으면 그 항목은 0이고 사용량을 모르는 응답이다")
    fun markUnreportedUsage(
        usage: String,
        inputTokens: Int,
        outputTokens: Int
    ) = runBlocking {
        val completion = clientOf(CapturingExchangeFunction("""{"choices":[],"usage":$usage}""")).complete(REQUEST)

        assertFalse(completion.usageReported)
        assertEquals(inputTokens, completion.usage.inputTokens)
        assertEquals(outputTokens, completion.usage.outputTokens)
    }

    @Test
    @DisplayName("응답이 usage·모델·choices를 보고하지 않으면 사용량은 0, 모델은 요청한 code, text는 빈 문자열이다")
    fun fillMissingResponseFields() = runBlocking {
        val completion = clientOf(CapturingExchangeFunction("""{"choices":[]}""")).complete(REQUEST)

        assertEquals("", completion.text)
        assertEquals(MODEL.code, completion.servedModel)
        assertEquals(0, completion.usage.inputTokens)
        assertEquals(0, completion.usage.outputTokens)
        assertFalse(completion.usageReported)
    }

    @Test
    @DisplayName("응답이 모델을 보고하지 않으면 기록 모델은 요청한 code다")
    fun recordRequestedModelWhenResponseOmitsModel() = runBlocking {
        val blank = clientOf(
            CapturingExchangeFunction("""{"model":"  ","choices":[{"message":{"content":"{}"}}]}""")
        ).complete(REQUEST)
        val missing = clientOf(
            CapturingExchangeFunction("""{"choices":[{"message":{"content":"{}"}}]}""")
        ).complete(REQUEST)

        assertEquals(MODEL.code, blank.servedModel)
        assertEquals(MODEL.code, missing.servedModel)
    }

    @Test
    @DisplayName("응답 message의 content가 null이면 text는 빈 문자열이다")
    fun fillNullContentWithEmptyText() = runBlocking {
        val completion = clientOf(
            CapturingExchangeFunction("""{"model":"test-model","choices":[{"message":{"content":null}}]}""")
        ).complete(REQUEST)

        assertEquals("", completion.text)
    }

    @ParameterizedTest
    @CsvSource("-1, 8", "12, -1")
    @DisplayName("응답의 token 수가 음수면 INVALID_RESPONSE로 분류한다")
    fun classifyNegativeUsageAsInvalidResponse(
        promptTokens: Int,
        completionTokens: Int
    ) = runBlocking {
        val client = clientOf(
            CapturingExchangeFunction(
                """{"model":"test-model","choices":[{"message":{"content":"{}"}}],"usage":{"prompt_tokens":$promptTokens,"completion_tokens":$completionTokens}}"""
            )
        )

        val exception = assertFailsWith<LlmProviderException> { client.complete(REQUEST) }

        assertEquals(LlmFailureCode.LLM_INVALID_RESPONSE, exception.failure.code)
        assertEquals(
            "LLM usage is negative. prompt_tokens=$promptTokens, completion_tokens=$completionTokens",
            exception.failure.message
        )
    }

    @Test
    @DisplayName("응답 형식은 항상 JSON 객체로 요청한다")
    fun alwaysRequestJsonObjectResponseFormat() = runBlocking {
        val exchange = CapturingExchangeFunction(completionResponse())

        clientOf(exchange).complete(REQUEST)

        assertEquals("json_object", exchange.sentBody.path("response_format").path("type").asString())
    }

    @Test
    @DisplayName("reasoning effort가 OMIT이면 요청에 싣지 않고, 값이 있으면 소문자 이름으로 싣는다")
    fun serializeReasoningEffortPerModel() = runBlocking {
        val omitted = CapturingExchangeFunction(completionResponse())
        clientOf(omitted, model = LlmModel.GROQ_QWEN3_27B).complete(REQUEST)
        val none = CapturingExchangeFunction(completionResponse())
        clientOf(none, model = LlmModel.OLLAMA_QWEN3_9B).complete(REQUEST)

        assertTrue(omitted.sentBody.path("reasoning_effort").isMissingNode)
        assertEquals("none", none.sentBody.path("reasoning_effort").asString())
    }

    @Test
    @DisplayName("429 응답을 RATE_LIMITED로 분류하고 Retry-After를 보존한다")
    fun classifyTooManyRequestsAsRateLimited() = runBlocking {
        val client = clientOf(errorExchangeFunction(HttpStatus.TOO_MANY_REQUESTS, retryAfterSeconds = 30))

        val exception = assertFailsWith<LlmProviderException> { client.complete(REQUEST) }

        assertEquals(LlmFailureCode.LLM_RATE_LIMITED, exception.failure.code)
        assertEquals(429, exception.failure.statusCode)
        assertEquals(30_000L, exception.failure.retryAfterMillis)
    }

    @ParameterizedTest
    @CsvSource(
        "400, LLM_REQUEST_REJECTED",
        "413, LLM_INPUT_TOO_LARGE",
        "422, LLM_REQUEST_REJECTED",
        "401, LLM_UNAUTHORIZED",
        "402, LLM_PAYMENT_REQUIRED",
        "403, LLM_FORBIDDEN",
        "404, LLM_MODEL_NOT_FOUND",
        "429, LLM_RATE_LIMITED",
        "500, LLM_SERVER_ERROR",
        "503, LLM_SERVER_ERROR",
        "409, LLM_UNKNOWN_ERROR"
    )
    @DisplayName("HTTP status를 실패 코드로 옮기고 status를 보존한다")
    fun classifyHttpStatus(status: Int, code: LlmFailureCode) = runBlocking {
        val client = clientOf(errorExchangeFunction(HttpStatus.valueOf(status)))

        val exception = assertFailsWith<LlmProviderException> { client.complete(REQUEST) }

        assertEquals(code, exception.failure.code)
        assertEquals(status, exception.failure.statusCode)
        assertEquals(LlmProvider.GROQ, exception.failure.provider)
    }

    @Test
    @DisplayName("오류 응답의 본문은 메시지가 아니라 응답 앞부분에 남긴다")
    fun keepErrorBodyOutOfMessage() = runBlocking {
        val client = clientOf(errorExchangeFunction(HttpStatus.BAD_REQUEST))

        val exception = assertFailsWith<LlmProviderException> { client.complete(REQUEST) }

        assertEquals("""{"error":{"message":"provider rejected the request"}}""", exception.failure.responseExcerpt)
        assertEquals("${LlmFailureCode.LLM_REQUEST_REJECTED.defaultMessage}. status=400", exception.failure.message)
        assertEquals(MODEL, exception.failure.model)
    }

    @ParameterizedTest
    @CsvSource("length, true", "stop, false", ", false")
    @DisplayName("finish_reason이 length일 때만 출력이 끊긴 응답이다")
    fun markOutputTruncated(finishReason: String?, truncated: Boolean) = runBlocking {
        val value = finishReason?.let { "\"$it\"" } ?: "null"
        val client = clientOf(
            CapturingExchangeFunction("""{"choices":[{"message":{"content":"{}"},"finish_reason":$value}]}""")
        )

        assertEquals(truncated, client.complete(REQUEST).outputTruncated)
    }

    @Test
    @DisplayName("Retry-After는 429에만 보존한다")
    fun keepRetryAfterOnlyForRateLimit() = runBlocking {
        val client = clientOf(errorExchangeFunction(HttpStatus.SERVICE_UNAVAILABLE, retryAfterSeconds = 30))

        val exception = assertFailsWith<LlmProviderException> { client.complete(REQUEST) }

        assertNull(exception.failure.retryAfterMillis)
    }

    @Test
    @DisplayName("timeout 예외가 cause 체인에 있으면 TIMEOUT으로 분류한다")
    fun classifyTimeoutFromCauseChain() = runBlocking {
        val client = clientOf(
            ExchangeFunction {
                Mono.error(
                    WebClientRequestException(
                        IllegalStateException("wrapped", ReadTimeoutException.INSTANCE),
                        HttpMethod.POST,
                        URI.create("https://llm.example.com/v1/chat/completions"),
                        HttpHeaders.EMPTY
                    )
                )
            }
        )

        val exception = assertFailsWith<LlmProviderException> { client.complete(REQUEST) }

        assertEquals(LlmFailureCode.LLM_TIMEOUT, exception.failure.code)
        assertTrue(exception.failure.transient)
    }

    @Test
    @DisplayName("timeout이 아닌 연결 실패는 NETWORK_ERROR로 분류한다")
    fun classifyConnectionFailureAsNetworkTransientError() = runBlocking {
        val client = clientOf(
            ExchangeFunction {
                Mono.error(
                    WebClientRequestException(
                        java.net.ConnectException("connection refused"),
                        HttpMethod.POST,
                        URI.create("https://llm.example.com/v1/chat/completions"),
                        HttpHeaders.EMPTY
                    )
                )
            }
        )

        val exception = assertFailsWith<LlmProviderException> { client.complete(REQUEST) }

        assertEquals(LlmFailureCode.LLM_NETWORK_ERROR, exception.failure.code)
        assertTrue(exception.failure.transient)
    }

    @Test
    @DisplayName("응답 body가 규격의 JSON이 아니면 INVALID_RESPONSE로 분류한다")
    fun classifyUndecodableBodyAsInvalidResponse() = runBlocking {
        val client = clientOf(CapturingExchangeFunction("not json"))

        val exception = assertFailsWith<LlmProviderException> { client.complete(REQUEST) }

        assertEquals(LlmFailureCode.LLM_INVALID_RESPONSE, exception.failure.code)
        assertEquals(LlmFailureAttribution.INPUT, exception.failure.attribution)
        assertFalse(exception.failure.transient)
    }

    @Test
    @DisplayName("키워드 확장 요청을 chat completions API로 보내고 keywords JSON 객체 응답을 변환한다")
    fun expandKeyword() = runBlocking {
        val exchange = CapturingExchangeFunction(
            """
            {
              "model": "test-model",
              "choices": [{"message": {"content": "{\"keywords\":[\"AI 반도체\", \"GPU\", \"NVIDIA 실적\"]}"}}],
              "usage": {"prompt_tokens": 12, "completion_tokens": 8}
            }
            """.trimIndent()
        )

        val result = modelOf(exchange).expandKeyword(keyword = AiKeyword.of("NVIDIA"), maxExpansions = 2)

        assertEquals(listOf("AI 반도체", "GPU"), result.expandedKeywords.map { it.value })
        assertEquals("test-model", result.metadata.model)
        assertEquals(12, result.metadata.tokenUsage.inputTokens)
        assertEquals(8, result.metadata.tokenUsage.outputTokens)

        assertEquals("/v1/chat/completions", exchange.request.url().path)
        assertEquals(MODEL.code, exchange.sentBody.path("model").asString())
        assertEquals(KeywordExpansionPrompt.system, exchange.sentBody.path("messages").get(0).path("content").asString())
        val userInput = JSON.readTree(exchange.sentBody.path("messages").get(1).path("content").asString())
        assertEquals("NVIDIA", userInput.path("keyword").asString())
        assertEquals(2, userInput.path("maxExpansions").asInt())
        assertEquals(KeywordExpansionPrompt.maxTokens, exchange.sentBody.path("max_tokens").asInt())
    }

    @Test
    @DisplayName("story 요약 요청을 chat completions API로 보내고 JSON 객체 응답과 metadata를 변환한다")
    fun summarizeStoryWithMetadata() = runBlocking {
        val exchange = CapturingExchangeFunction(
            """
            {
              "model": "test-model",
              "choices": [
                {
                  "message": {
                    "content": "{\"title\":\"NVIDIA 실적 기대\",\"content\":\"NVIDIA 관련 뉴스가 AI 수요를 중심으로 전개됐다.\",\"sentiment\":\"POSITIVE\",\"developmentKind\":\"DEVELOPMENT\"}"
                  }
                }
              ],
              "usage": {"prompt_tokens": 30, "completion_tokens": 15}
            }
            """.trimIndent()
        )

        val result = modelOf(exchange).summarizeStory(
            keywords = listOf(AiKeyword.of("NVIDIA")),
            previousSummary = null,
            articles = listOf(AiTestFixture.storySummaryArticle(title = "NVIDIA AI GPU demand rises"))
        )

        assertEquals("NVIDIA 실적 기대", result.title)
        assertEquals(NewsSummarySentiment.POSITIVE, result.sentiment)
        assertEquals(LlmProvider.GROQ, result.metadata.provider)
        assertEquals(MODEL.code, result.metadata.requestedModel)
        assertEquals("test-model", result.metadata.model)
        assertEquals(StorySummaryPrompt.version, result.metadata.promptVersion)
        assertEquals(30, result.metadata.tokenUsage.inputTokens)
        assertEquals(15, result.metadata.tokenUsage.outputTokens)

        val userInput = JSON.readTree(exchange.sentBody.path("messages").get(1).path("content").asString())
        assertEquals("NVIDIA", userInput.path("storyKeywords").get(0).asString())
        assertEquals("NVIDIA AI GPU demand rises", userInput.path("articles").get(0).path("title").asString())
        assertEquals(StorySummaryPrompt.maxTokens, exchange.sentBody.path("max_tokens").asInt())
    }

    private fun clientOf(
        exchangeFunction: ExchangeFunction,
        model: LlmModel = MODEL
    ): OpenAiChatClient {
        return OpenAiChatClient(
            webClient = WebClient.builder()
                .baseUrl("https://llm.example.com/v1")
                .exchangeFunction(exchangeFunction)
                .build(),
            model = model
        )
    }

    /**
     * client를 [PromptingLlmModel]에 끼운 것.
     *
     * 두 층이 맞물린 결과를 볼 때 쓴다.
     */
    private fun modelOf(exchangeFunction: ExchangeFunction): PromptingLlmModel {
        return PromptingLlmModel(
            client = clientOf(exchangeFunction),
            jsonMapper = JSON,
            model = MODEL,
            inputBudget = AiTestFixture.inputBudget()
        )
    }

    private fun completionResponse(): String = """{"model":"test-model","choices":[{"message":{"content":"{}"}}]}"""

    private fun errorExchangeFunction(
        status: HttpStatus,
        retryAfterSeconds: Long? = null
    ): ExchangeFunction {
        return ExchangeFunction {
            val response = ClientResponse.create(status)
                .header("Content-Type", "application/json")
                .body("""{"error":{"message":"provider rejected the request"}}""")

            retryAfterSeconds?.let { response.header(HttpHeaders.RETRY_AFTER, it.toString()) }

            Mono.just(response.build())
        }
    }

    private companion object {
        val MODEL: LlmModel = LlmModel.GROQ_QWEN3_27B
        val JSON: JsonMapper = JsonMapper.builder().build()
        val REQUEST = LlmCompletionRequest(
            use = LlmUse.KEYWORD_EXPANSION,
            system = "system prompt",
            user = """{"keyword":"NVIDIA"}""",
            maxOutputTokens = 64
        )
    }
}
