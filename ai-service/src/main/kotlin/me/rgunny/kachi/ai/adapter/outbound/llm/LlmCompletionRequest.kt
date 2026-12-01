package me.rgunny.kachi.ai.adapter.outbound.llm

/**
 * 생성 요청 하나의 내용.
 *
 * [user]는 입력 데이터를 직렬화한 JSON 문자열이다.
 */
data class LlmCompletionRequest(
    val system: String,
    val user: String,
    val maxOutputTokens: Int
)
