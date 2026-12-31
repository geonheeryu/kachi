package me.rgunny.kachi.collector.config

import java.time.Duration

/**
 * outbox 발행 재시도 설정.
 */
data class CollectorOutboxRetryProperties(
    val baseDelay: Duration,
    val maxDelay: Duration,
    val multiplier: Double
)
