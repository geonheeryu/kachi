package me.rgunny.kachi.ai.application.port.inbound.outbox.model

import java.time.Instant

/**
 * relay tick 한 번의 처리 집계.
 */
data class RelayAiOutboxResult(
    val processed: Int,
    val published: Int,
    val retried: Int,
    val dead: Int,
    val staleRecovered: Int,
    val completedAt: Instant
)
