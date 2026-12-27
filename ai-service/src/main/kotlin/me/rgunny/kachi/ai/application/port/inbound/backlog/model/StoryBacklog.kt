package me.rgunny.kachi.ai.application.port.inbound.backlog.model

import java.time.Instant

/**
 * 한 시점에 측정한 요약 대기와 격리 현황.
 *
 * [oldestPendingAt]은 격리되지 않은 story에서 요약을 가장 오래 기다린 기사가 붙은 시각이고, 기다리는 기사가 없으면 null이다.
 * [oldestQuarantinedAt]은 지금 격리된 story 가운데 가장 이른 격리 시각이고, 격리된 story가 없으면 null이다.
 */
data class StoryBacklog(
    val measuredAt: Instant,
    val oldestPendingAt: Instant?,
    val quarantinedCount: Int,
    val oldestQuarantinedAt: Instant?
)
