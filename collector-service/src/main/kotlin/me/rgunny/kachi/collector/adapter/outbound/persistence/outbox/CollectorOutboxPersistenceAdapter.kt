package me.rgunny.kachi.collector.adapter.outbound.persistence.outbox

import java.time.Instant
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import me.rgunny.kachi.collector.application.port.outbound.outbox.CollectorOutboxPersistencePort
import me.rgunny.kachi.collector.domain.outbox.CollectorOutbox
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxClaim
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxId
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxStatus
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.FindAndModifyOptions
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.core.query.Update
import org.springframework.stereotype.Component

/**
 * outbox 저장소 출력 포트의 MongoDB 구현.
 */
@Component
class CollectorOutboxPersistenceAdapter(
    private val mongoTemplate: ReactiveMongoTemplate
) : CollectorOutboxPersistencePort {

    override suspend fun save(outbox: CollectorOutbox): CollectorOutbox {
        return mongoTemplate.save(CollectorOutboxMongoDocument.fromDomain(outbox))
            .awaitSingle()
            .toDomain()
    }

    override suspend fun findById(id: CollectorOutboxId): CollectorOutbox? {
        return mongoTemplate.findById(id.value, CollectorOutboxMongoDocument::class.java)
            .awaitSingleOrNull()
            ?.toDomain()
    }

    override suspend fun findPublishable(now: Instant, batchSize: Int): List<CollectorOutbox> {
        val query = Query.query(
            Criteria.where(FIELD_STATUS).`is`(CollectorOutboxStatus.PENDING.name)
                .and(FIELD_NEXT_RETRY_AT).lte(now)
        ).with(PUBLISH_ORDER).limit(batchSize)

        return findAll(query)
    }

    override suspend fun findStalePublishing(threshold: Instant, batchSize: Int): List<CollectorOutbox> {
        val query = Query.query(
            Criteria.where(FIELD_STATUS).`is`(CollectorOutboxStatus.PUBLISHING.name)
                .and(FIELD_CLAIMED_AT).lt(threshold)
        ).with(Sort.by(Sort.Direction.ASC, FIELD_CLAIMED_AT)).limit(batchSize)

        return findAll(query)
    }

    override suspend fun findByStatus(status: CollectorOutboxStatus, batchSize: Int): List<CollectorOutbox> {
        val query = Query.query(
            Criteria.where(FIELD_STATUS).`is`(status.name)
        ).with(PUBLISH_ORDER).limit(batchSize)

        return findAll(query)
    }

    override suspend fun findOldestCreatedAt(statuses: Set<CollectorOutboxStatus>): Instant? {
        return mongoTemplate.findOne(oldestCreatedQuery(statuses), CollectorOutboxMongoDocument::class.java)
            .awaitSingleOrNull()
            ?.createdAt
    }

    override suspend fun countByStatus(status: CollectorOutboxStatus): Long {
        return mongoTemplate.count(statusQuery(status), CollectorOutboxMongoDocument::class.java)
            .awaitSingle()
    }

    override suspend fun claimPublishing(id: CollectorOutboxId, claimedBy: String, now: Instant): CollectorOutbox? {
        val query = Query.query(
            Criteria.where(FIELD_ID).`is`(id.value)
                .and(FIELD_STATUS).`is`(CollectorOutboxStatus.PENDING.name)
                .and(FIELD_NEXT_RETRY_AT).lte(now)
        )
        val update = Update()
            .set(FIELD_STATUS, CollectorOutboxStatus.PUBLISHING.name)
            .set(FIELD_CLAIMED_BY, claimedBy)
            .set(FIELD_CLAIMED_AT, now)
            .set(FIELD_UPDATED_AT, now)

        return mongoTemplate.findAndModify(
            query,
            update,
            FindAndModifyOptions.options().returnNew(true),
            CollectorOutboxMongoDocument::class.java
        ).awaitSingleOrNull()?.toDomain()
    }

    override suspend fun finalize(outbox: CollectorOutbox, expectedClaim: CollectorOutboxClaim): Boolean {
        val query = Query.query(
            Criteria.where(FIELD_ID).`is`(outbox.id.value)
                .and(FIELD_STATUS).`is`(CollectorOutboxStatus.PUBLISHING.name)
                .and(FIELD_CLAIMED_BY).`is`(expectedClaim.claimedBy)
                .and(FIELD_CLAIMED_AT).`is`(expectedClaim.claimedAt)
        )
        val update = Update()
            .set(FIELD_STATUS, outbox.status.name)
            .set(FIELD_RETRY_COUNT, outbox.retryCount)
            .set(FIELD_NEXT_RETRY_AT, outbox.nextRetryAt)
            .set(FIELD_LAST_ERROR, outbox.lastError)
            .set(FIELD_PUBLISHED_AT, outbox.publishedAt)
            // 확정과 함께 비우는 소유권
            .set(FIELD_CLAIMED_BY, null)
            .set(FIELD_CLAIMED_AT, null)
            .set(FIELD_UPDATED_AT, outbox.updatedAt)

        return mongoTemplate.updateFirst(query, update, CollectorOutboxMongoDocument::class.java)
            .awaitSingle()
            .matchedCount == 1L
    }

    override suspend fun recoverDead(outbox: CollectorOutbox): Boolean {
        val query = Query.query(
            Criteria.where(FIELD_ID).`is`(outbox.id.value)
                .and(FIELD_STATUS).`is`(CollectorOutboxStatus.DEAD.name)
        )
        val update = Update()
            .set(FIELD_STATUS, outbox.status.name)
            .set(FIELD_RETRY_COUNT, outbox.retryCount)
            .set(FIELD_NEXT_RETRY_AT, outbox.nextRetryAt)
            .set(FIELD_LAST_ERROR, outbox.lastError)
            .set(FIELD_PUBLISHED_AT, outbox.publishedAt)
            .set(FIELD_CLAIMED_BY, null)
            .set(FIELD_CLAIMED_AT, null)
            .set(FIELD_UPDATED_AT, outbox.updatedAt)

        return mongoTemplate.findAndModify(
            query,
            update,
            CollectorOutboxMongoDocument::class.java
        ).awaitSingleOrNull() != null
    }

    private suspend fun findAll(query: Query): List<CollectorOutbox> {
        return mongoTemplate.find(query, CollectorOutboxMongoDocument::class.java)
            .collectList()
            .awaitSingle()
            .map { it.toDomain() }
    }

    private companion object {
        const val FIELD_ID = "_id"
        const val FIELD_RETRY_COUNT = "retryCount"
        const val FIELD_NEXT_RETRY_AT = "nextRetryAt"
        const val FIELD_LAST_ERROR = "lastError"
        const val FIELD_PUBLISHED_AT = "publishedAt"
        const val FIELD_CLAIMED_BY = "claimedBy"
        const val FIELD_CLAIMED_AT = "claimedAt"
        const val FIELD_UPDATED_AT = "updatedAt"

        // 오래 기다린 행부터, 같은 시각이면 먼저 만들어진 행부터 나가는 순서
        val PUBLISH_ORDER: Sort = Sort.by(Sort.Direction.ASC, FIELD_NEXT_RETRY_AT, FIELD_CREATED_AT)
    }
}

private const val FIELD_STATUS = "status"
private const val FIELD_CREATED_AT = "createdAt"

/**
 * 주어진 상태의 행 가운데 가장 먼저 만들어진 하나를 찾는 조회문을 만드는 함수.
 */
internal fun oldestCreatedQuery(statuses: Set<CollectorOutboxStatus>): Query {
    return Query(Criteria.where(FIELD_STATUS).`in`(statuses.map { it.name }))
        .with(Sort.by(Sort.Direction.ASC, FIELD_CREATED_AT))
        .limit(1)
}

/**
 * 한 상태의 행을 모두 고르는 조회문을 만드는 함수.
 */
internal fun statusQuery(status: CollectorOutboxStatus): Query {
    return Query(Criteria.where(FIELD_STATUS).`is`(status.name))
}
