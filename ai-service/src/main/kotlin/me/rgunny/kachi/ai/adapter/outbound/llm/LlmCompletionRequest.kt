package me.rgunny.kachi.ai.adapter.outbound.llm

import me.rgunny.kachi.ai.domain.llm.LlmUse

/**
 * 생성 요청 하나의 내용.
 *
 * [use]는 지표에만 쓰고 LLM에 보내지 않는다.
 * [user]는 입력 데이터를 직렬화한 JSON 문자열이다.
 */
data class LlmCompletionRequest(
    val use: LlmUse,
    val system: String,
    val user: String,
    val maxOutputTokens: Int
) {

    /** [system]과 [user]를 더한 글자 수. */
    val inputChars: Int
        get() = system.length + user.length
}
