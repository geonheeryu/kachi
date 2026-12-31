package me.rgunny.kachi.ai.adapter.inbound.outbox

import java.time.Instant

/**
 * 현재 인스턴스에서 실행 중인 relay tick의 최소 메타데이터.
 */
data class RunningAiOutboxRelay(
    val startedAt: Instant
)
