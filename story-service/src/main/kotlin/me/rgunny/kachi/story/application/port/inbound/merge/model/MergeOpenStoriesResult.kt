package me.rgunny.kachi.story.application.port.inbound.merge.model

/**
 * 병합 스캔 한 번의 결과.
 */
data class MergeOpenStoriesResult(
    val scannedCount: Int,
    val mergedCount: Int,
    val conflictedCount: Int,
    val indexReassignFailureCount: Int
)
