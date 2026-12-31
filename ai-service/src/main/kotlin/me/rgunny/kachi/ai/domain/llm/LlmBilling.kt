package me.rgunny.kachi.ai.domain.llm

/**
 * 제공자 계정의 과금 방식.
 */
enum class LlmBilling {
    FREE_TIER,
    METERED,
    SUBSCRIPTION,
    SELF_HOSTED
}
