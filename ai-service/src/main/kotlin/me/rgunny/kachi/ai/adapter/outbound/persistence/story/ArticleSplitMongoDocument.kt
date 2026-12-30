package me.rgunny.kachi.ai.adapter.outbound.persistence.story

import java.time.Instant
import me.rgunny.kachi.ai.domain.story.ArticleSplit

/**
 * 기사 document 안에 두는 분리 요청과 분리의 기록.
 */
data class ArticleSplitMongoDocument(
    val requestId: String?,
    val requestedAt: Instant?,
    val rejected: Boolean,
    val mismatches: Int,
    val splitAt: Instant?
) {

    fun toDomain(): ArticleSplit {
        return ArticleSplit(
            requestId = requestId,
            requestedAt = requestedAt,
            rejected = rejected,
            mismatches = mismatches,
            splitAt = splitAt
        )
    }

    companion object {
        fun fromDomain(split: ArticleSplit): ArticleSplitMongoDocument {
            return ArticleSplitMongoDocument(
                requestId = split.requestId,
                requestedAt = split.requestedAt,
                rejected = split.rejected,
                mismatches = split.mismatches,
                splitAt = split.splitAt
            )
        }
    }
}
