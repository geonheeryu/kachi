package me.rgunny.kachi.ai.adapter.outbound.llm.openai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.reactor.awaitSingle
import me.rgunny.kachi.ai.adapter.outbound.llm.LlmCompletion
import me.rgunny.kachi.ai.adapter.outbound.llm.LlmCompletionClient
import me.rgunny.kachi.ai.adapter.outbound.llm.LlmCompletionRequest
import me.rgunny.kachi.ai.adapter.outbound.llm.openai.dto.OpenAiChatMessage
import me.rgunny.kachi.ai.adapter.outbound.llm.openai.dto.OpenAiChatRequest
import me.rgunny.kachi.ai.adapter.outbound.llm.openai.dto.OpenAiChatResponse
import me.rgunny.kachi.ai.adapter.outbound.llm.openai.dto.OpenAiResponseFormat
import me.rgunny.kachi.ai.application.exception.LlmProviderException
import me.rgunny.kachi.ai.domain.llm.LlmFailure
import me.rgunny.kachi.ai.domain.llm.LlmFailureCode
import me.rgunny.kachi.ai.domain.llm.LlmModel
import me.rgunny.kachi.ai.domain.llm.TokenUsage
import org.springframework.http.HttpHeaders
import org.springframework.web.reactive.function.client.ClientResponse
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.WebClientRequestException
import org.springframework.web.reactive.function.client.bodyToMono
import reactor.core.publisher.Mono

/**
 * OpenAI chat completions 규격으로 모델 하나를 부르는 client.
 *
 * 요청을 system·user 메시지로 옮기고, 응답에서 content·모델 이름·token 사용량·끊김 여부를 꺼내고, HTTP status를 [LlmFailureCode]로 옮긴다.
 * 어느 제공자의 어느 모델을 부르는지는 [model]이, 주소·인증·timeout은 [webClient]가 정한다.
 * JSON 모드(`response_format`)는 항상 켠다.
 * 호출 실패는 전부 [LlmProviderException]이며 재시도는 하지 않는다.
 */
class OpenAiChatClient(
    private val webClient: WebClient,
    private val model: LlmModel
) : LlmCompletionClient {

    override suspend fun complete(request: LlmCompletionRequest): LlmCompletion {
        val options = OpenAiRequestOptions.from(model.options)

        val response = try {
            webClient.post()
                .uri(CHAT_COMPLETIONS_PATH)
                .bodyValue(
                    OpenAiChatRequest(
                        model = model.code,
                        messages = listOf(
                            OpenAiChatMessage(role = "system", content = request.system),
                            OpenAiChatMessage(role = "user", content = request.user)
                        ),
                        max_tokens = request.maxOutputTokens,
                        response_format = OpenAiResponseFormat.JSON_OBJECT,
                        reasoning_effort = options.reasoningEffort,
                        thinking = options.thinking
                    )
                )
                // status와 Retry-After 헤더를 함께 읽는 exchange(retrieve()는 헤더 접근 불가)
                .exchangeToMono { response ->
                    if (response.statusCode().isError) {
                        errorResponse(response)
                    } else {
                        response.bodyToMono<OpenAiChatResponse>()
                    }
                }
                .awaitSingle()
        } catch (exception: CancellationException) {
            // coroutine 취소(provider 장애 아님)
            throw exception
        } catch (exception: LlmProviderException) {
            throw exception
        } catch (exception: Exception) {
            throw transportException(exception)
        }

        return completionOf(response)
    }

    /**
     * 응답을 [LlmCompletion]으로 옮기고 응답이 주지 않은 값을 채운다.
     */
    private fun completionOf(response: OpenAiChatResponse): LlmCompletion {
        val choice = response.choices.firstOrNull()
        val promptTokens = response.usage?.prompt_tokens
        val completionTokens = response.usage?.completion_tokens
        val inputTokens = promptTokens ?: 0
        val outputTokens = completionTokens ?: 0

        if (inputTokens < 0 || outputTokens < 0) {
            throw LlmProviderException(
                failure(
                    code = LlmFailureCode.LLM_INVALID_RESPONSE,
                    message = "LLM usage is negative. prompt_tokens=$inputTokens, completion_tokens=$outputTokens"
                )
            )
        }

        return LlmCompletion(
            text = choice?.message?.content.orEmpty(),
            servedModel = response.model?.takeIf { it.isNotBlank() } ?: model.code,
            usage = TokenUsage(inputTokens = inputTokens, outputTokens = outputTokens),
            usageReported = promptTokens != null && completionTokens != null,
            outputTruncated = choice?.finish_reason == FINISH_REASON_LENGTH
        )
    }

    /**
     * 오류 응답의 status와 header를 body보다 먼저 읽어 분류에 사용한다.
     */
    private fun errorResponse(response: ClientResponse): Mono<OpenAiChatResponse> {
        val statusCode = response.statusCode().value()
        val retryAfterMillis = retryAfterMillis(response.headers().asHttpHeaders())

        return response.bodyToMono<String>()
            .defaultIfEmpty("")
            .flatMap { body ->
                Mono.error<OpenAiChatResponse>(httpException(statusCode, retryAfterMillis, body))
            }
    }

    private fun httpException(
        statusCode: Int,
        retryAfterMillis: Long?,
        body: String
    ): LlmProviderException {
        // 요청 본문(400·422), 입력의 양(413), 모델(404), 계정(401·402·403)
        val code = when (statusCode) {
            HTTP_BAD_REQUEST, HTTP_UNPROCESSABLE_CONTENT -> LlmFailureCode.LLM_REQUEST_REJECTED
            HTTP_PAYLOAD_TOO_LARGE -> LlmFailureCode.LLM_INPUT_TOO_LARGE
            HTTP_UNAUTHORIZED -> LlmFailureCode.LLM_UNAUTHORIZED
            HTTP_PAYMENT_REQUIRED -> LlmFailureCode.LLM_PAYMENT_REQUIRED
            HTTP_FORBIDDEN -> LlmFailureCode.LLM_FORBIDDEN
            HTTP_NOT_FOUND -> LlmFailureCode.LLM_MODEL_NOT_FOUND
            HTTP_TOO_MANY_REQUESTS -> LlmFailureCode.LLM_RATE_LIMITED
            in HTTP_SERVER_ERROR_RANGE -> LlmFailureCode.LLM_SERVER_ERROR
            else -> LlmFailureCode.LLM_UNKNOWN_ERROR
        }

        return LlmProviderException(
            failure(
                code = code,
                message = "${code.defaultMessage}. status=$statusCode",
                statusCode = statusCode,
                retryAfterMillis = retryAfterMillis.takeIf { code == LlmFailureCode.LLM_RATE_LIMITED },
                responseExcerpt = LlmFailure.excerptOf(body)
            )
        )
    }

    /**
     * 응답을 받지 못했거나 읽지 못한 실패를 분류한다.
     *
     * timeout은 예외 체인 전체에서 찾는다(최상위 타입만으로는 판별 불가).
     */
    private fun transportException(exception: Exception): LlmProviderException {
        val code = when {
            OpenAiHttpExceptionClassifier.isTimeout(exception) -> LlmFailureCode.LLM_TIMEOUT
            exception is WebClientRequestException -> LlmFailureCode.LLM_NETWORK_ERROR
            // body 해석 실패(provider 계약 위반, 재시도 없음)
            else -> LlmFailureCode.LLM_INVALID_RESPONSE
        }

        return LlmProviderException(
            failure = failure(
                code = code,
                message = exception.message?.takeIf { it.isNotBlank() } ?: code.defaultMessage
            ),
            cause = exception
        )
    }

    private fun retryAfterMillis(headers: HttpHeaders): Long? {
        return headers.getFirst(HttpHeaders.RETRY_AFTER)
            ?.toLongOrNull()
            ?.takeIf { it >= 0 }
            ?.let { it * MILLIS_PER_SECOND }
    }

    private fun failure(
        code: LlmFailureCode,
        message: String = code.defaultMessage,
        statusCode: Int? = null,
        retryAfterMillis: Long? = null,
        responseExcerpt: String? = null
    ): LlmFailure {
        return LlmFailure(
            code = code,
            model = model,
            message = message,
            statusCode = statusCode,
            retryAfterMillis = retryAfterMillis,
            responseExcerpt = responseExcerpt
        )
    }

    companion object {
        /** chat completions 생성 endpoint 경로. */
        const val CHAT_COMPLETIONS_PATH = "/chat/completions"

        private const val HTTP_BAD_REQUEST = 400
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_PAYMENT_REQUIRED = 402
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_NOT_FOUND = 404
        private const val HTTP_PAYLOAD_TOO_LARGE = 413
        private const val HTTP_UNPROCESSABLE_CONTENT = 422
        private const val HTTP_TOO_MANY_REQUESTS = 429
        private val HTTP_SERVER_ERROR_RANGE = 500..599

        /** 출력이 `max_tokens`에서 끊겼을 때의 `finish_reason`. */
        private const val FINISH_REASON_LENGTH = "length"
        private const val MILLIS_PER_SECOND = 1_000L
    }
}
