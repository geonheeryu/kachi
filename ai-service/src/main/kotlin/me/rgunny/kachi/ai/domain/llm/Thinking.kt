package me.rgunny.kachi.ai.domain.llm

/**
 * 추론(thinking) 단계를 별도 필드로 켜고 끄는 모델의 옵션.
 */
enum class Thinking {
    OMIT,
    ENABLED,
    DISABLED
}
