package me.rgunny.kachi.ai.adapter.outbound.llm

import me.rgunny.kachi.ai.domain.llm.LlmInputBudget
import me.rgunny.kachi.ai.domain.llm.TokenUsage

/**
 * 생성 응답 하나의 내용.
 *
 * 응답이 주지 않은 값은 [LlmCompletionClient] 구현이 채운다.
 * [text]는 생성 결과가 없으면 빈 문자열이다.
 * [servedModel]은 응답이 보고한 모델 이름이고, 보고하지 않으면 요청한 모델 code다.
 * [usage]는 응답이 보고하지 않은 항목이 0이다.
 * [usageReported]는 응답이 입력과 출력 token 수를 모두 보고했다는 뜻이다.
 * [outputTruncated]는 출력이 token 상한에서 끊겼다는 뜻이다.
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
     *
     * token 수를 보고하지 않은 응답은 판정할 수 없어 false다.
     */
    fun truncatesInputOf(request: LlmCompletionRequest, budget: LlmInputBudget): Boolean {
        return usageReported && budget.suspectsTruncation(request.inputChars, usage.inputTokens)
    }
}
