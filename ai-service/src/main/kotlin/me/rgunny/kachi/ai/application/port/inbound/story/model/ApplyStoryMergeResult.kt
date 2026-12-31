package me.rgunny.kachi.ai.application.port.inbound.story.model

/**
 * story 병합 반영의 결과.
 */
data class ApplyStoryMergeResult(
    val replayed: Boolean,
    val movedPendingCount: Int
)
