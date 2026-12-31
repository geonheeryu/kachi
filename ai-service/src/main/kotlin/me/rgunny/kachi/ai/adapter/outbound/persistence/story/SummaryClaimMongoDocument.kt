package me.rgunny.kachi.ai.adapter.outbound.persistence.story

import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.ai.domain.story.SummaryClaim

/**
 * story document 안에 저장하는, 요약을 맡은 워커의 표시.
 */
data class SummaryClaimMongoDocument(
    val token: UUID,
    val expiresAt: Instant
) {

    fun toDomain(): SummaryClaim = SummaryClaim(token = token, expiresAt = expiresAt)

    companion object {
        fun fromDomain(claim: SummaryClaim): SummaryClaimMongoDocument {
            return SummaryClaimMongoDocument(token = claim.token, expiresAt = claim.expiresAt)
        }
    }
}
