package me.rgunny.kachi.ai.application.port.outbound.llm.model

import me.rgunny.kachi.ai.domain.llm.LlmFailureCode
import java.time.Instant

/**
 * 구성상 장애로 모델이나 제공자를 한동안 후보에서 뺀 상태.
 */
data class LlmHold(
    val code: LlmFailureCode,
    val until: Instant
) {
    fun isActive(now: Instant): Boolean = now < until
}
