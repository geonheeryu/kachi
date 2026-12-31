package me.rgunny.kachi.ai.adapter.outbound.llm

import java.time.Duration

/**
 * rate limit 응답을 받은 모델을 얼마나 쉬게 할지 정하는 설정.
 */
data class LlmCooldownSettings(
    val default: Duration,
    val max: Duration
) {
    init {
        require(!default.isNegative && !default.isZero) {
            "cooldown 기본값은 양수여야 합니다"
        }
        require(max >= default) {
            "cooldown 최대값은 기본값 이상이어야 합니다"
        }
    }
}
