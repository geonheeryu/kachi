package me.rgunny.kachi.ai.adapter.outbound.persistence.story

import java.time.Instant
import kotlinx.coroutines.reactive.awaitFirstOrNull
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import me.rgunny.kachi.ai.adapter.outbound.persistence.outbox.AiOutboxMongoDocument
import me.rgunny.kachi.ai.adapter.outbound.persistence.quarantine.StoryQuarantineMongoDocument
import me.rgunny.kachi.ai.adapter.outbound.persistence.staleOnWriteConflict
import me.rgunny.kachi.ai.application.port.outbound.story.AiStoryPersistencePort
import me.rgunny.kachi.ai.application.port.outbound.story.model.QuarantinedStories
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryArticleChange
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryArticleChanges
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryChange
import me.rgunny.kachi.ai.application.port.outbound.story.model.StoryMerge
import me.rgunny.kachi.ai.domain.story.AiStory
import me.rgunny.kachi.ai.domain.story.StoryId
import org.bson.Document
import org.springframework.dao.DuplicateKeyException
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.aggregation.AccumulatorOperators
import org.springframework.data.mongodb.core.aggregation.Aggregation
import org.springframework.data.mongodb.core.aggregation.AggregationUpdate
import org.springframework.data.mongodb.core.aggregation.ArithmeticOperators
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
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

    override suspend fun findDue(now: Instant): AiStory? {
        return mongoTemplate.findOne(dueQuery(now), AiStoryMongoDocument::class.java)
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
            AiStoryMongoDocument.casQuery(story.storyId, expectedVersion),
            AiStoryMongoDocument.fromDomain(story)
        ).awaitSingleOrNull() != null
    }

    override suspend fun findOldestPendingAt(): Instant? {
        return mongoTemplate.findOne(oldestPendingQuery(), AiStoryMongoDocument::class.java)
            .awaitSingleOrNull()
            ?.oldestPendingAt
    }

    override suspend fun findOldestDueSince(now: Instant): Instant? {
        val aggregation = Aggregation.newAggregation(
            AiStoryMongoDocument::class.java,
            Aggregation.match(dueCriteria(now)),
            Aggregation.project()
                .and(AccumulatorOperators.Max.maxOf("summaryDueAt").and("oldestPendingAt")).`as`("dueSince"),
            Aggregation.group().min("dueSince").`as`("oldestDueSince")
        )

        return mongoTemplate.aggregate(aggregation, Document::class.java)
            .awaitFirstOrNull()
            ?.getDate("oldestDueSince")
            ?.toInstant()
    }

    override suspend fun measureQuarantined(): QuarantinedStories {
        val aggregation = Aggregation.newAggregation(
            AiStoryMongoDocument::class.java,
            Aggregation.match(quarantinedCriteria()),
            Aggregation.group()
                .count().`as`("count")
                .min("quarantinedAt").`as`("oldestQuarantinedAt")
                .sum("pendingCount").`as`("pendingArticleCount")
        )

        return mongoTemplate.aggregate(aggregation, QuarantinedStories::class.java)
            .awaitFirstOrNull()
            ?: QuarantinedStories.NONE
    }

    override suspend fun merge(merge: StoryMerge): Boolean {
        val absorbed = merge.absorbed.story
        val absorbing = merge.absorbing.story

        return staleOnWriteConflict(stale = false) {
            transactionalOperator.executeAndAwait { transaction ->
                if (!write(merge.absorbed) || !write(merge.absorbing) || !merge.splitPendings.all { write(it) }) {
                    transaction.setRollbackOnly()
                    return@executeAndAwait false
                }

                mongoTemplate.updateMulti(
                    Query(AiStoryArticleMongoDocument.movedByMergeAfter(absorbed.storyId, absorbed.summarizedThroughSeq)),
                    AggregationUpdate.update()
                        .set("storyId").toValue(absorbing.storyId.value)
                        .set("seq").toValue(ArithmeticOperators.valueOf("seq").add(merge.seqOffset)),
                    AiStoryArticleMongoDocument::class.java
                ).awaitSingle()
                merge.closedQuarantine?.let { mongoTemplate.save(StoryQuarantineMongoDocument.fromDomain(it)).awaitSingle() }
                merge.exclusionNotice?.let { mongoTemplate.insert(AiOutboxMongoDocument.fromDomain(it)).awaitSingle() }

                true
            }
        }
    }

    override suspend fun saveChanges(changes: StoryArticleChanges): Boolean {
        return staleOnWriteConflict(stale = false) {
            transactionalOperator.executeAndAwait { transaction ->
                if (!changes.stories.all { write(it) } || !changes.articles.all { write(it) }) {
                    transaction.setRollbackOnly()
                    return@executeAndAwait false
                }
                changes.outboxes.forEach { mongoTemplate.insert(AiOutboxMongoDocument.fromDomain(it)).awaitSingle() }

                true
            }
        }
    }

    private suspend fun write(change: StoryChange): Boolean {
        val expectedVersion = change.expectedVersion ?: return open(change.story)

        return update(change.story, expectedVersion)
    }

    /**
     * 새 story를 저장하고, 다른 트랜잭션이 먼저 열었으면 false를 돌려주는 함수.
     */
    private suspend fun open(story: AiStory): Boolean {
        return try {
            save(story)

            true
        } catch (error: DuplicateKeyException) {
            false
        }
    }

    private suspend fun write(change: StoryArticleChange): Boolean {
        return mongoTemplate.findAndReplace(
            AiStoryArticleMongoDocument.casQuery(change.before),
            AiStoryArticleMongoDocument.fromDomain(change.after)
        ).awaitSingleOrNull() != null
    }
}

/**
 * [dueCriteria]의 story 하나를 예정 시각 순으로 찾는 조회문을 만드는 함수.
 */
internal fun dueQuery(now: Instant): Query {
    return Query(dueCriteria(now))
        .with(Sort.by(Sort.Direction.ASC, "summaryDueAt"))
        .limit(1)
}

/**
 * 예정 시각이 [now]까지 왔고 맡은 워커가 없거나 맡은 시한이 지난 story를 고르는 조건을 만드는 함수.
 *
 * 흡수되거나 격리된 story의 summaryDueAt은 null이다.
 */
internal fun dueCriteria(now: Instant): Criteria {
    return Criteria.where("summaryDueAt").lte(now)
        .orOperator(
            Criteria.where("claim").`is`(null),
            Criteria.where("claim.expiresAt").lte(now)
        )
}

/**
 * 격리된 story를 고르는 조건을 만드는 함수.
 */
internal fun quarantinedCriteria(): Criteria = Criteria.where("quarantinedAt").ne(null)

/**
 * 격리되지 않은 story 가운데 가장 오래 기다린 미요약 기사를 가진 하나를 찾는 조회문을 만드는 함수.
 *
 * 미요약 기사가 없거나 흡수된 story의 oldestPendingAt은 null이다.
 */
internal fun oldestPendingQuery(): Query {
    return Query(
        Criteria.where("oldestPendingAt").ne(null)
            .and("quarantinedAt").`is`(null)
    )
        .with(Sort.by(Sort.Direction.ASC, "oldestPendingAt"))
        .limit(1)
}
