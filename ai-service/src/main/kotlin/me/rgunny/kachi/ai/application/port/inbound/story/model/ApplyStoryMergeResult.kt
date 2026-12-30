package me.rgunny.kachi.ai.application.port.inbound.story.model

/**
 * story 병합 반영의 결과.
 *
 * [replayed]는 병합이 이미 반영되어 있었다는 뜻이다.
 * [movedPendingCount]는 흡수한 story로 옮겨진 미요약 기사 수다.
 */
data class ApplyStoryMergeResult(
    val replayed: Boolean,
    val movedPendingCount: Int
)
