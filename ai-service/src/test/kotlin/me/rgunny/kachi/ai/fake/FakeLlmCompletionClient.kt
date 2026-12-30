package me.rgunny.kachi.ai.fake

import me.rgunny.kachi.ai.adapter.outbound.llm.LlmCompletion
import me.rgunny.kachi.ai.adapter.outbound.llm.LlmCompletionClient
import me.rgunny.kachi.ai.adapter.outbound.llm.LlmCompletionRequest
import me.rgunny.kachi.ai.domain.llm.TokenUsage

/**
 * 정해 둔 응답을 돌려주거나 정해 둔 예외를 던지면서 받은 요청을 보관하는 [LlmCompletionClient] fake.
 */
class FakeLlmCompletionClient(
    private val completion: LlmCompletion = completionOf("{}"),
    private val failure: Exception? = null
) : LlmCompletionClient {

    val requests: MutableList<LlmCompletionRequest> = mutableListOf()

    override suspend fun complete(request: LlmCompletionRequest): LlmCompletion {
        requests += request
        failure?.let { throw it }

        return completion
    }

    companion object {

        fun completionOf(
            text: String,
            servedModel: String = "test-model",
            usage: TokenUsage = TokenUsage(inputTokens = 10, outputTokens = 10),
            usageReported: Boolean = true,
            outputTruncated: Boolean = false
        ): LlmCompletion {
            return LlmCompletion(
                text = text,
                servedModel = servedModel,
                usage = usage,
                usageReported = usageReported,
                outputTruncated = outputTruncated
            )
        }
    }
}
