package me.rgunny.kachi.ai.domain.llm

/**
 * 모델별 요청 옵션.
 */
data class LlmRequestOptions(
    val reasoningEffort: ReasoningEffort,
    val thinking: Thinking
)
