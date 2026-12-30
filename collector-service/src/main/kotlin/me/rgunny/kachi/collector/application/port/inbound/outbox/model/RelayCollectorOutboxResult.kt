package me.rgunny.kachi.collector.application.port.inbound.outbox.model

import java.time.Instant

/**
 * relay tick 한 번의 처리 집계.
 *
 * [processed]는 소유권을 잡아 실제로 다룬 행 수이고, 다른 인스턴스가 먼저 가져간 행은 세지 않는다.
 * [retried]는 이번에 발행하지 못해 다음 차례로 미룬 행이며,
 * [dead]는 재시도해도 결과가 같은 실패라 발행을 포기한 행이다.
 */
data class RelayCollectorOutboxResult(
    val processed: Int,
    val published: Int,
    val retried: Int,
    val dead: Int,
    val staleRecovered: Int,
    val completedAt: Instant
)
