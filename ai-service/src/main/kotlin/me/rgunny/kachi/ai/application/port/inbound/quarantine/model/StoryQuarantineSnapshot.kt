package me.rgunny.kachi.ai.application.port.inbound.quarantine.model

import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantine
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantineId
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantineReason
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantineStatus
import me.rgunny.kachi.ai.domain.story.StoryId

/**
 * 조회 응답이 쓰는 story 격리 기록 스냅샷.
 */
data class StoryQuarantineSnapshot(
    val id: StoryQuarantineId,
    val storyId: StoryId,
    val reason: StoryQuarantineReason,
    val articleNewsId: UUID?,
    val status: StoryQuarantineStatus,
    val quarantinedAt: Instant,
    val closedAt: Instant?
) {
    companion object {

        fun from(quarantine: StoryQuarantine): StoryQuarantineSnapshot {
            return StoryQuarantineSnapshot(
                id = quarantine.id,
                storyId = quarantine.storyId,
                reason = quarantine.reason,
                articleNewsId = quarantine.articleNewsId,
                status = quarantine.status,
                quarantinedAt = quarantine.quarantinedAt,
                closedAt = quarantine.closedAt
            )
        }
    }
}
