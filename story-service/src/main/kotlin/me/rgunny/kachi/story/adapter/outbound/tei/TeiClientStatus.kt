package me.rgunny.kachi.story.adapter.outbound.tei

import me.rgunny.kachi.story.domain.inference.InferenceTarget

/**
 * 추론 서버 하나의 서킷 상태 스냅샷.
 *
 * Resilience4j는 최소 호출 수에 닿기 전의 [failureRate]와 [slowCallRate]를 -1.0으로 낸다.
 */
data class TeiClientStatus(
    val target: InferenceTarget,
    val circuitBreakerState: String,
    val failureRate: Float,
    val slowCallRate: Float,
    val bufferedCalls: Int,
    val successfulCalls: Int,
    val failedCalls: Int,
    val notPermittedCalls: Long
)
