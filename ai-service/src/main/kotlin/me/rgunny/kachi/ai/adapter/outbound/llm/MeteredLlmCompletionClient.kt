package me.rgunny.kachi.ai.adapter.outbound.llm

import me.rgunny.kachi.ai.adapter.monitoring.LlmMetrics
import me.rgunny.kachi.ai.domain.llm.LlmInputBudget
import me.rgunny.kachi.ai.domain.llm.LlmModel

/**
 * 받은 응답의 token 사용량, 글자당 token, 잘린 것으로 보이는 입력을 [LlmMetrics]로 기록하는 데코레이터.
 */
class MeteredLlmCompletionClient(
    private val delegate: LlmCompletionClient,
    private val model: LlmModel,
    private val inputBudget: LlmInputBudget,
    private val metrics: LlmMetrics
) : LlmCompletionClient {

    override suspend fun complete(request: LlmCompletionRequest): LlmCompletion {
        val completion = delegate.complete(request)
        metrics.recordUsage(model = model, use = request.use, usage = completion.usage, reported = completion.usageReported)
        if (completion.usageReported) {
            metrics.recordTokensPerChar(model, inputTokens = completion.usage.inputTokens, inputChars = request.inputChars)
        }
        if (completion.truncatesInputOf(request, inputBudget)) {
            metrics.recordInputTruncated(model)
        }

        return completion
    }
}
