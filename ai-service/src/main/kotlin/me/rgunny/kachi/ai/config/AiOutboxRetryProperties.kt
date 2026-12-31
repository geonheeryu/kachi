package me.rgunny.kachi.ai.config

import java.time.Duration

/**
 * outbox 발행 재시도 설정.
 */
data class AiOutboxRetryProperties(
    val baseDelay: Duration,
    val maxDelay: Duration,
    val multiplier: Double
)
