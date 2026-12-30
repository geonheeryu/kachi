package me.rgunny.kachi.ai.adapter.outbound.persistence.quarantine

import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.ai.adapter.outbound.persistence.LlmAttemptMongoDocument
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantine
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantineId
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantineReason
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantineStatus
import me.rgunny.kachi.ai.domain.story.StoryId
import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.index.CompoundIndex
import org.springframework.data.mongodb.core.index.CompoundIndexes
import org.springframework.data.mongodb.core.mapping.Document

/**
 * story 격리 기록의 MongoDB Document.
 *
 * status index는 상태별 목록에, storyId index는 한 story의 가장 최근 격리를 찾는 조회에 쓰인다.
 */
@Document(collection = "ai_story_quarantines")
@CompoundIndexes(
    CompoundIndex(
        name = "ix_ai_story_quarantines_status_quarantined_at",
        def = "{'status': 1, 'quarantinedAt': -1, '_id': -1}"
    ),
    CompoundIndex(
        name = "ix_ai_story_quarantines_story_quarantined_at",
        def = "{'storyId': 1, 'quarantinedAt': -1}"
    )
)
data class StoryQuarantineMongoDocument(
    @Id
    val id: UUID,
    val storyId: UUID,
    val reason: StoryQuarantineReason,
    val articleNewsId: UUID?,
    val attempts: List<LlmAttemptMongoDocument>,
    val excludedNewsIds: List<UUID>,
    val status: StoryQuarantineStatus,
    val quarantinedAt: Instant,
    val closedAt: Instant?
) {

    fun toDomain(): StoryQuarantine {
        return StoryQuarantine.restore(
            id = StoryQuarantineId.of(id),
            storyId = StoryId.of(storyId),
            reason = reason,
            articleNewsId = articleNewsId,
            attempts = attempts.map { it.toDomain() },
            excludedNewsIds = excludedNewsIds,
            status = status,
            quarantinedAt = quarantinedAt,
            closedAt = closedAt
        )
    }

    companion object {
        fun fromDomain(quarantine: StoryQuarantine): StoryQuarantineMongoDocument {
            return StoryQuarantineMongoDocument(
                id = quarantine.id.value,
                storyId = quarantine.storyId.value,
                reason = quarantine.reason,
                articleNewsId = quarantine.articleNewsId,
                attempts = quarantine.attempts.map(LlmAttemptMongoDocument::fromDomain),
                excludedNewsIds = quarantine.excludedNewsIds,
                status = quarantine.status,
                quarantinedAt = quarantine.quarantinedAt,
                closedAt = quarantine.closedAt
            )
        }
    }
}
