package me.rgunny.kachi.story.application.port.inbound.index.model

/**
 * 색인 재구축 한 번의 결과.
 */
data class RebuildCandidateIndexResult(
    val scannedCount: Int,
    val indexedCount: Int,
    val skippedClosedCount: Int
)
