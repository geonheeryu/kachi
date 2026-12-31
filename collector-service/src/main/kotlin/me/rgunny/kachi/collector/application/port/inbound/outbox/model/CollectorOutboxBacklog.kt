package me.rgunny.kachi.collector.application.port.inbound.outbox.model

import java.time.Instant

/**
 * 한 시점에 측정한 outbox 발행 대기 현황(발행이 끝나지 않은 행이 없으면 [oldestPendingAt]은 null).
 */
data class CollectorOutboxBacklog(
    val measuredAt: Instant,
    val oldestPendingAt: Instant?,
    val deadCount: Long
)
