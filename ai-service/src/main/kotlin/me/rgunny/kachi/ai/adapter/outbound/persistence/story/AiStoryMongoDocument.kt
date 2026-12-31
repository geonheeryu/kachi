package me.rgunny.kachi.ai.adapter.outbound.persistence.story

import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.ai.domain.keyword.AiKeyword
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.StoryId
import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.index.CompoundIndex
import org.springframework.data.mongodb.core.index.CompoundIndexes
import org.springframework.data.mongodb.core.mapping.Document
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query

/**
 * story 상태 사본의 MongoDB Document.
 *
 * _id는 storyId이며 story 하나당 document 하나다.
 * summaryDueAt index는 예정 시각이 지난 story의 조회에 쓰인다.
 * oldestPendingAt index는 요약을 가장 오래 기다린 story 하나의 조회에 쓰인다.
 * quarantinedAt index는 격리된 story의 집계에 쓰인다.
 */
@Document(collection = "stories")
@CompoundIndexes(
    CompoundIndex(
        name = "ix_stories_summary_due_at",
        def = "{'summaryDueAt': 1}"
    ),
    CompoundIndex(
        name = "ix_stories_oldest_pending_at",
        def = "{'oldestPendingAt': 1}"
    ),
    CompoundIndex(
        name = "ix_stories_quarantined_at",
        def = "{'quarantinedAt': 1}"
    )
)
data class AiStoryMongoDocument(
    @Id
    val id: UUID,
    val keywords: List<String>,
    val articleCount: Int,
    val sourceVersion: Long,
    val latestVersion: Long,
    val latestVersionAt: Instant?,
    val summarizedKeywords: List<String>,
    val lastSeq: Long,
    val summarizedThroughSeq: Long,
    val pendingCount: Int,
    val oldestPendingAt: Instant?,
    val summaryDueAt: Instant?,
    val round: SummaryRoundMongoDocument?,
    val roundRestarts: Int,
    val unnotifiedExclusions: List<UUID>,
    val quarantinedAt: Instant?,
    val claim: SummaryClaimMongoDocument?,
    val retryAfter: Instant?,
    val retryAttempts: Int,
    val mergedInto: UUID?,
    val version: Long,
    val updatedAt: Instant
) {

    fun toDomain(): AiStory {
        return AiStory.restore(
            storyId = StoryId.of(id),
            keywords = keywords.map(AiKeyword::of),
            articleCount = articleCount,
            sourceVersion = sourceVersion,
            latestVersion = latestVersion,
            latestVersionAt = latestVersionAt,
            summarizedKeywords = summarizedKeywords.map(AiKeyword::of),
            lastSeq = lastSeq,
            summarizedThroughSeq = summarizedThroughSeq,
            pendingCount = pendingCount,
            oldestPendingAt = oldestPendingAt,
            summaryDueAt = summaryDueAt,
            round = round?.toDomain(),
            roundRestarts = roundRestarts,
            unnotifiedExclusions = unnotifiedExclusions,
            quarantinedAt = quarantinedAt,
            claim = claim?.toDomain(),
            retryAfter = retryAfter,
            retryAttempts = retryAttempts,
            mergedInto = mergedInto?.let(StoryId::of),
            version = version,
            updatedAt = updatedAt
        )
    }

    companion object {
        fun fromDomain(story: AiStory): AiStoryMongoDocument {
            return AiStoryMongoDocument(
                id = story.storyId.value,
                keywords = story.keywords.map { it.value },
                articleCount = story.articleCount,
                sourceVersion = story.sourceVersion,
                latestVersion = story.latestVersion,
                latestVersionAt = story.latestVersionAt,
                summarizedKeywords = story.summarizedKeywords.map { it.value },
                lastSeq = story.lastSeq,
                summarizedThroughSeq = story.summarizedThroughSeq,
                pendingCount = story.pendingCount,
                oldestPendingAt = story.oldestPendingAt,
                summaryDueAt = story.summaryDueAt,
                round = story.round?.let(SummaryRoundMongoDocument::fromDomain),
                roundRestarts = story.roundRestarts,
                unnotifiedExclusions = story.unnotifiedExclusions,
                quarantinedAt = story.quarantinedAt,
                claim = story.claim?.let(SummaryClaimMongoDocument::fromDomain),
                retryAfter = story.retryAfter,
                retryAttempts = story.retryAttempts,
                mergedInto = story.mergedInto?.value,
                version = story.version,
                updatedAt = story.updatedAt
            )
        }

        /**
         * 저장된 version이 [expectedVersion]인 story를 고르는 CAS 조회문을 만드는 함수.
         */
        fun casQuery(storyId: StoryId, expectedVersion: Long): Query {
            return Query(
                Criteria.where("_id").`is`(storyId.value)
                    .and("version").`is`(expectedVersion)
            )
        }
    }
}
