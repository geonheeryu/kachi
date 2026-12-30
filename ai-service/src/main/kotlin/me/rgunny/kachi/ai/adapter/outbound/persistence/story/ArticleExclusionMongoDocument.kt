package me.rgunny.kachi.ai.adapter.outbound.persistence.story

import java.time.Instant
import me.rgunny.kachi.ai.adapter.outbound.persistence.LlmAttemptMongoDocument
import me.rgunny.kachi.ai.domain.story.ArticleExclusion
import me.rgunny.kachi.ai.domain.story.ArticleExclusionReason

/**
 * 기사 document 안에 두는 제외 기록.
 *
 * @property acknowledged [acknowledgedAt]이 있는지(부분 index의 등호 조건에 쓰는 파생값)
 */
data class ArticleExclusionMongoDocument(
    val reason: ArticleExclusionReason,
    val excludedAt: Instant,
    val attempts: List<LlmAttemptMongoDocument>,
    val acknowledgedAt: Instant?,
    val acknowledged: Boolean
) {

    fun toDomain(): ArticleExclusion {
        return ArticleExclusion(
            reason = reason,
            excludedAt = excludedAt,
            attempts = attempts.map { it.toDomain() },
            acknowledgedAt = acknowledgedAt
        )
    }

    companion object {
        fun fromDomain(exclusion: ArticleExclusion): ArticleExclusionMongoDocument {
            return ArticleExclusionMongoDocument(
                reason = exclusion.reason,
                excludedAt = exclusion.excludedAt,
                attempts = exclusion.attempts.map(LlmAttemptMongoDocument::fromDomain),
                acknowledgedAt = exclusion.acknowledgedAt,
                acknowledged = exclusion.acknowledgedAt != null
            )
        }
    }
}
