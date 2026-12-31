package me.rgunny.kachi.ai.domain.outbox

/**
 * outbox 행의 발행 상태.
 */
enum class AiOutboxStatus {
    PENDING,
    PUBLISHING,
    PUBLISHED,
    DEAD
}
