package me.rgunny.kachi.ai.adapter.outbound.llm

import java.time.Duration

/**
 * 구성상 장애로 보류한 모델과 제공자를 언제 다시 시도할지 정하는 설정.
 */
data class LlmHoldSettings(
    val reprobeAfter: Duration
) {
    init {
        require(!reprobeAfter.isNegative && !reprobeAfter.isZero) {
            "hold reprobe-after는 양수여야 합니다"
        }
    }
}
