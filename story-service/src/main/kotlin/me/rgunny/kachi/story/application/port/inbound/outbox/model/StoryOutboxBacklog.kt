package me.rgunny.kachi.story.application.port.inbound.outbox.model

import java.time.Instant

/**
 * 한 시점에 측정한 outbox 발행 대기 현황(대기하는 행이 없으면 [oldestPendingAt]은 null).
 */
data class StoryOutboxBacklog(
    val measuredAt: Instant,
    val oldestPendingAt: Instant?,
    val deadCount: Long
)
