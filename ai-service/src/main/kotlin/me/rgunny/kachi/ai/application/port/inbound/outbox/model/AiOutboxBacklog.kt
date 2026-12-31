package me.rgunny.kachi.ai.application.port.inbound.outbox.model

import java.time.Instant

/**
 * 한 시점에 측정한 outbox 발행 대기 현황.
 */
data class AiOutboxBacklog(
    val measuredAt: Instant,
    val oldestPendingAt: Instant?,
    val deadCount: Long
)
