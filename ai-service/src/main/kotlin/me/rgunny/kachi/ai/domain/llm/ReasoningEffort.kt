package me.rgunny.kachi.ai.domain.llm

/**
 * 모델이 답하기 전에 쓰는 추론(thinking) 토큰의 양.
 */
enum class ReasoningEffort {
    OMIT,
    NONE,
    LOW,
    MEDIUM,
    HIGH,
    MAX
}
