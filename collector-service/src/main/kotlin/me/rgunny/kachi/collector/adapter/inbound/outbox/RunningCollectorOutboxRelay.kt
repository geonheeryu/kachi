package me.rgunny.kachi.collector.adapter.inbound.outbox

import java.time.Instant

/**
 * lock을 쥐고 실행 중인 relay tick의 최소 메타데이터.
 */
data class RunningCollectorOutboxRelay(
    val startedAt: Instant
)
