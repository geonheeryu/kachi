package me.rgunny.kachi.ai.adapter.outbound.persistence.story

import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import me.rgunny.kachi.ai.adapter.outbound.persistence.quarantine.StoryQuarantineMongoDocument
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryPersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.model.SummaryDueCondition
import me.rgunny.kachi.ai.domain.quarantine.StoryQuarantineStatus
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.StoryId
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.core.query.Update
import org.springframework.stereotype.Component
import org.springframework.transaction.reactive.TransactionalOperator
import org.springframework.transaction.reactive.executeAndAwait

/**
 * story 상태 사본 출력 포트의 MongoDB 구현.
 *
 * 갱신은 _id와 version을 함께 조건으로 거는 교체다. version이 다르면 아무것도 바꾸지 않는다.
 */
@Component
class AiStoryPersistenceAdapter(
    private val mongoTemplate: ReactiveMongoTemplate,
    private val transactionalOperator: TransactionalOperator
) : AiStoryPersistencePort {

    override suspend fun findByStoryId(storyId: StoryId): AiStory? {
        return mongoTemplate.findById(storyId.value, AiStoryMongoDocument::class.java)
            .awaitSingleOrNull()
            ?.toDomain()
    }

    override suspend fun save(story: AiStory): AiStory {
        return mongoTemplate.insert(AiStoryMongoDocument.fromDomain(story))
            .awaitSingle()
            .toDomain()
    }

    override suspend fun update(story: AiStory, expectedVersion: Long): Boolean {
        return mongoTemplate.findAndReplace(
            casQuery(story.storyId, expectedVersion),
            AiStoryMongoDocument.fromDomain(story)
        ).awaitSingleOrNull() != null
    }

    override suspend fun findSummaryDue(condition: SummaryDueCondition, limit: Int): List<AiStory> {
        val criteria = Criteria.where("pendingCount").gte(1)
            .and("mergedInto").isNull()
            .and("_id").nin(findQuarantinedStoryIds())
            .orOperator(
                Criteria.where("latestVersionAt").isNull()
                    .and("oldestPendingAt").lte(condition.firstWaitedSince),
                Criteria.where("latestVersionAt").lte(condition.waitedSince),
                Criteria.where("latestVersionAt").lte(condition.fullSince)
                    .and("pendingCount").gte(condition.minNewArticles)
            )
        val query = Query(criteria)
            .with(Sort.by(Sort.Direction.ASC, "oldestPendingAt"))
            .limit(limit)

        return mongoTemplate.find(query, AiStoryMongoDocument::class.java)
            .collectList()
            .awaitSingle()
            .map { it.toDomain() }
    }

    override suspend fun findOldestPendingAt(excluded: Set<StoryId>): Instant? {
        return mongoTemplate.findOne(oldestPendingQuery(excluded), AiStoryMongoDocument::class.java)
            .awaitSingleOrNull()
            ?.oldestPendingAt
    }

    /**
     * 두 story의 CAS 교체와 미요약 기사의 소속 이동을 한 트랜잭션으로 쓴다.
     *
     * 어느 한쪽의 version이 어긋나면 전부 되돌리고 false를 돌려준다.
     */
    override suspend fun merge(
        absorbed: AiStory,
        expectedAbsorbedVersion: Long,
        absorbing: AiStory,
        expectedAbsorbingVersion: Long
    ): Boolean {
        return transactionalOperator.executeAndAwait { transaction ->
            val absorbedReplaced = mongoTemplate.findAndReplace(
                casQuery(absorbed.storyId, expectedAbsorbedVersion),
                AiStoryMongoDocument.fromDomain(absorbed)
            ).awaitSingleOrNull()
            val absorbingReplaced = mongoTemplate.findAndReplace(
                casQuery(absorbing.storyId, expectedAbsorbingVersion),
                AiStoryMongoDocument.fromDomain(absorbing)
            ).awaitSingleOrNull()

            if (absorbedReplaced == null || absorbingReplaced == null) {
                transaction.setRollbackOnly()
                return@executeAndAwait false
            }

            mongoTemplate.updateMulti(
                Query(
                    Criteria.where("storyId").`is`(absorbed.storyId.value)
                        .and("summarizedInVersion").isNull()
                ),
                Update.update("storyId", absorbing.storyId.value),
                AiStoryArticleMongoDocument::class.java
            ).awaitSingle()

            true
        }
    }

    private suspend fun findQuarantinedStoryIds(): List<UUID> {
        return mongoTemplate.query(StoryQuarantineMongoDocument::class.java)
            .distinct("storyId")
            .matching(Query(Criteria.where("status").`is`(StoryQuarantineStatus.QUARANTINED.name)))
            .`as`(UUID::class.java)
            .all()
            .collectList()
            .awaitSingle()
    }

    private fun casQuery(storyId: StoryId, expectedVersion: Long): Query {
        return Query(
            Criteria.where("_id").`is`(storyId.value)
                .and("version").`is`(expectedVersion)
        )
    }
}

/**
 * 가장 오래 기다린 미요약 기사를 가진 story 하나를 찾는 조회문을 만드는 함수.
 *
 * 미요약 기사가 없거나 흡수된 story의 oldestPendingAt은 null이다.
 */
internal fun oldestPendingQuery(excluded: Set<StoryId>): Query {
    return Query(
        Criteria.where("oldestPendingAt").ne(null)
            .and("_id").nin(excluded.map { it.value })
    )
        .with(Sort.by(Sort.Direction.ASC, "oldestPendingAt"))
        .limit(1)
}
