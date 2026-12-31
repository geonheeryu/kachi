package me.rgunny.kachi.collector.domain.outbox

/**
 * outbox 행의 발행 상태.
 */
enum class CollectorOutboxStatus {
    PENDING,
    PUBLISHING,
    PUBLISHED,
    DEAD
}
