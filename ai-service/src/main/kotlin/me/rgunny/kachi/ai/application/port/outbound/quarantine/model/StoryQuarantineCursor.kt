package me.rgunny.kachi.ai.application.port.outbound.quarantine.model

import java.time.Instant
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantineId

/**
 * 격리 시각의 내림차순으로 읽은 마지막 격리 기록의 위치.
 *
 * 격리 시각이 같으면 [quarantineId]의 내림차순이다.
 */
data class StoryQuarantineCursor(
    val quarantinedAt: Instant,
    val quarantineId: StoryQuarantineId
)
