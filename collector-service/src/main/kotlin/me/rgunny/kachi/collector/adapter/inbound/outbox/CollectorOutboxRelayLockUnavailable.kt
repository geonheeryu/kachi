package me.rgunny.kachi.collector.adapter.inbound.outbox

/**
 * lock을 확인할 수 없어 tick을 시작하지 않은 결과.
 */
data class CollectorOutboxRelayLockUnavailable(
    val cause: Throwable
) : CollectorOutboxRelayExecutionResult
