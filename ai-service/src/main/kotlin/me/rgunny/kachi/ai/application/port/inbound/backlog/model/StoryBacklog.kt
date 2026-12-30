package me.rgunny.kachi.ai.application.port.inbound.backlog.model

import java.time.Instant

/**
 * 한 시점에 측정한 요약, 격리, 분리 응답, 제외 확인의 대기 현황.
 *
 * 시각은 가장 오래된 것이고, 해당하는 것이 없으면 null이다.
 *
 * @property oldestDueSince 요약할 시각이 됐고 맡은 워커가 없는 story가 기다리기 시작한 시각
 * @property oldestPendingAt 격리되지 않은 story에서 요약을 기다리는 기사가 붙은 시각
 * @property quarantinedPendingCount 격리에 묶여 요약되지 않는 기사 수
 * @property oldestSplitRequestedAt 응답을 기다리는 분리 요청의 시각
 * @property unreviewedExclusionCount 관리자가 확인하지 않은 제외 기사 수
 */
data class StoryBacklog(
    val measuredAt: Instant,
    val oldestDueSince: Instant?,
    val oldestPendingAt: Instant?,
    val quarantinedCount: Int,
    val oldestQuarantinedAt: Instant?,
    val quarantinedPendingCount: Int,
    val splitPendingCount: Int,
    val oldestSplitRequestedAt: Instant?,
    val unreviewedExclusionCount: Int,
    val oldestUnreviewedExclusionAt: Instant?
)
