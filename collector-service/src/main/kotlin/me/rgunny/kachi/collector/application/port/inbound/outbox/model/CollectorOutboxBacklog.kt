package me.rgunny.kachi.collector.application.port.inbound.outbox.model

import java.time.Instant

/**
 * 한 시점에 측정한 outbox 발행 대기 현황.
 *
 * [oldestPendingAt]은 발행이 끝나지 않은 행 가운데 가장 이른 생성 시각이고, 그런 행이 없으면 null이다.
 * [deadCount]는 재시도가 끝나 운영자의 복구를 기다리는 행의 수다.
 */
data class CollectorOutboxBacklog(
    val measuredAt: Instant,
    val oldestPendingAt: Instant?,
    val deadCount: Long
)
