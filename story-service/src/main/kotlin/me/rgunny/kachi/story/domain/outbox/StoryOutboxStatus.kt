package me.rgunny.kachi.story.domain.outbox

/**
 * outbox 행의 발행 상태.
 */
enum class StoryOutboxStatus {
    PENDING,
    PUBLISHING,
    PUBLISHED,
    DEAD
}
