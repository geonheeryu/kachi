package me.rgunny.kachi.story.application.port.inbound.close.model

import java.time.Instant

/**
 * 닫기 한 번의 결과.
 */
data class CloseIdleStoriesResult(
    val threshold: Instant,
    val closedCount: Int,
    val conflictedCount: Int,
    val indexDeleteFailureCount: Int
)
