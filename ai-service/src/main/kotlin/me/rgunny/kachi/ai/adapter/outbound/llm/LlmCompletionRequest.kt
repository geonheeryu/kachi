package me.rgunny.kachi.ai.adapter.outbound.llm

import me.rgunny.kachi.ai.domain.llm.LlmUse

/**
 * 생성 요청 하나의 내용.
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
