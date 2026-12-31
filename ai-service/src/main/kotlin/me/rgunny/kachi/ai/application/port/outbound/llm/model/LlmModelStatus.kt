package me.rgunny.kachi.ai.application.port.outbound.llm.model

import me.rgunny.kachi.ai.domain.llm.LlmBilling
import me.rgunny.kachi.ai.domain.llm.LlmModel
import java.time.Instant

/**
 * 모델 하나가 지금 호출 가능한지에 대한 스냅샷.
 *
 * Resilience4j는 최소 호출 수에 닿기 전의 [failureRate]와 [slowCallRate]를 -1.0으로 낸다.
 */
data class LlmModelStatus(
    val model: LlmModel,
    val billing: LlmBilling,
    val circuitBreakerState: String,
    val cooldownUntil: Instant?,
    val hold: LlmHold?,
    val failureRate: Float,
    val slowCallRate: Float,
    val bufferedCalls: Int,
    val successfulCalls: Int,
    val failedCalls: Int,
    val notPermittedCalls: Long
)
