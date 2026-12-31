package me.rgunny.kachi.ai.adapter.outbound.llm

import me.rgunny.kachi.ai.domain.llm.LlmInputBudget
import me.rgunny.kachi.ai.domain.llm.TokenUsage

/**
 * 생성 응답 하나의 내용.
 */
data class LlmCompletion(
    val text: String,
    val servedModel: String,
    val usage: TokenUsage,
    val usageReported: Boolean,
    val outputTruncated: Boolean
) {

    /**
     * 서버가 [request]의 입력을 잘라 읽은 것으로 보이는지 판정하는 함수.
     */
    fun truncatesInputOf(request: LlmCompletionRequest, budget: LlmInputBudget): Boolean {
        return usageReported && budget.suspectsTruncation(request.inputChars, usage.inputTokens)
    }
}
