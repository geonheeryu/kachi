package me.rgunny.kachi.ai.adapter.monitoring

/**
 * LLM 모델의 호출을 막는 차단 장치의 종류.
 */
enum class LlmBlockReason {
    CIRCUIT_OPEN,
    COOLDOWN,
    MODEL_HOLD,
    PROVIDER_HOLD
}
