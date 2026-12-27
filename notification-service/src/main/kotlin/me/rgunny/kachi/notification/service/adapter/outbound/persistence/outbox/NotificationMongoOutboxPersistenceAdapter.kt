package me.rgunny.kachi.notification.service.adapter.outbound.persistence.outbox

import java.time.Instant
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import me.rgunny.kachi.notification.application.port.outbound.outbox.NotificationOutboxPersistencePort
import me.rgunny.kachi.notification.domain.NotificationOutbox
import me.rgunny.kachi.notification.domain.NotificationOutboxId
import me.rgunny.kachi.notification.domain.NotificationOutboxStatus
import me.rgunny.kachi.notification.domain.NotificationStatus
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.notification.NotificationDocument
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.outbox.NotificationOutboxDocument
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.outbox.NotificationOutboxDocumentMapper
import org.bson.Document
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.FindAndModifyOptions
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.aggregation.Aggregation
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.core.query.Update
import org.springframework.stereotype.Repository

/**
 * NotificationOutboxPersistencePort MongoDB 구현.
 *
 * claimPublishing은 find -> markPublishing -> save로 구현하지 않는다.
 * `_id + PENDING` 조건을 가진 findAndModify로 처리해서 outbox 중복 발행을 막는다.
 */
@Repository
class NotificationMongoOutboxPersistenceAdapter(
    private val mongoTemplate: ReactiveMongoTemplate,
    private val mapper: NotificationOutboxDocumentMapper,
) : NotificationOutboxPersistencePort {

    override suspend fun findById(outboxId: NotificationOutboxId): NotificationOutbox? {
        return mongoTemplate.findById(outboxId.id.toString(), NotificationOutboxDocument::class.java)
            .map(mapper::toDomain)
            .awaitSingleOrNull()
    }

    override suspend fun findDead(batchSize: Int): List<NotificationOutbox> {
        // 운영자가 오래된 실패부터 확인할 수 있도록 retry 기준 시각과 생성 시각 순으로 정렬한다.
        val query = Query.query(
            Criteria.where(FIELD_OUTBOX_STATUS).`is`(NotificationOutboxStatus.DEAD.name)
        )
            .with(Sort.by(Sort.Order.asc(FIELD_NEXT_RETRY_AT), Sort.Order.asc(FIELD_CREATED_AT)))
            .limit(batchSize)

        return mongoTemplate.find(query, NotificationOutboxDocument::class.java)
            .map(mapper::toDomain)
            .collectList()
            .awaitSingle()
    }

    override suspend fun findOldestCreatedAt(statuses: Set<NotificationOutboxStatus>): Instant? {
        return mongoTemplate.findOne(oldestCreatedQuery(statuses), NotificationOutboxDocument::class.java)
            .awaitSingleOrNull()
            ?.createdAt
    }

    override suspend fun countDead(notificationStatuses: Set<NotificationStatus>): Long {
        val aggregation = Aggregation.newAggregation(
            Aggregation.match(Criteria.where(FIELD_OUTBOX_STATUS).`is`(NotificationOutboxStatus.DEAD.name)),
            Aggregation.project(FIELD_NOTIFICATION_ID),
            Aggregation.lookup(notificationCollection(), FIELD_NOTIFICATION_ID, FIELD_ID, JOINED_NOTIFICATION),
            Aggregation.match(
                Criteria.where("$JOINED_NOTIFICATION.$FIELD_NOTIFICATION_STATUS").`in`(notificationStatuses.map { it.name })
            ),
            Aggregation.count().`as`(FIELD_COUNT),
        )

        return mongoTemplate.aggregate(aggregation, NotificationOutboxDocument::class.java, Document::class.java)
            .next()
            .awaitSingleOrNull()
            ?.let { (it[FIELD_COUNT] as Number).toLong() }
            ?: 0
    }

    override suspend fun findPublishable(now: Instant, batchSize: Int): List<NotificationOutbox> {
        val query = Query.query(
            Criteria.where(FIELD_OUTBOX_STATUS).`is`(NotificationOutboxStatus.PENDING.name)
                .and(FIELD_NEXT_RETRY_AT).lte(now)
        )
            .with(Sort.by(Sort.Order.asc(FIELD_NEXT_RETRY_AT), Sort.Order.asc(FIELD_CREATED_AT)))
            .limit(batchSize)

        return mongoTemplate.find(query, NotificationOutboxDocument::class.java)
            .map(mapper::toDomain)
            .collectList()
            .awaitSingle()
    }

    override suspend fun claimPublishing(
        outboxId: NotificationOutboxId,
        claimedBy: String,
        now: Instant,
    ): NotificationOutbox? {
        require(claimedBy.isNotBlank()) { "claimedBy must not be blank" }

        val query = Query.query(
            Criteria.where(FIELD_ID).`is`(outboxId.id.toString())
                .and(FIELD_OUTBOX_STATUS).`is`(NotificationOutboxStatus.PENDING.name)
                .and(FIELD_NEXT_RETRY_AT).lte(now)
        )
        val update = Update()
            .set(FIELD_OUTBOX_STATUS, NotificationOutboxStatus.PUBLISHING.name)
            .set(FIELD_CLAIMED_AT, now)
            .set(FIELD_CLAIMED_BY, claimedBy)

        return mongoTemplate.findAndModify(
            query,
            update,
            FindAndModifyOptions.options().returnNew(true),
            NotificationOutboxDocument::class.java,
        )
            .map(mapper::toDomain)
            .awaitSingleOrNull()
    }

    override suspend fun finalizePublishing(
        outbox: NotificationOutbox,
        expectedClaimedAt: Instant,
        expectedClaimedBy: String,
    ): Boolean {
        val query = Query.query(
            Criteria.where(FIELD_ID).`is`(outbox.id.id.toString())
                .and(FIELD_OUTBOX_STATUS).`is`(NotificationOutboxStatus.PUBLISHING.name)
                .and(FIELD_CLAIMED_AT).`is`(expectedClaimedAt)
                .and(FIELD_CLAIMED_BY).`is`(expectedClaimedBy)
        )

        val finalized = mongoTemplate.findAndModify(
            query,
            finalizedUpdate(outbox),
            FindAndModifyOptions.options().returnNew(true),
            NotificationOutboxDocument::class.java,
        )
            .awaitSingleOrNull()

        return finalized != null
    }

    override suspend fun findStalePublishing(
        threshold: Instant,
        batchSize: Int,
    ): List<NotificationOutbox> {
        val query = Query.query(
            Criteria.where(FIELD_OUTBOX_STATUS).`is`(NotificationOutboxStatus.PUBLISHING.name)
                .and(FIELD_CLAIMED_AT).lt(threshold)
        )
            .with(Sort.by(Sort.Order.asc(FIELD_CLAIMED_AT)))
            .limit(batchSize)

        return mongoTemplate.find(query, NotificationOutboxDocument::class.java)
            .map(mapper::toDomain)
            .collectList()
            .awaitSingle()
    }

    private fun finalizedUpdate(outbox: NotificationOutbox): Update {
        val document = mapper.toDocument(outbox)

        return Update()
            .set(FIELD_OUTBOX_STATUS, document.outboxStatus)
            .set(FIELD_RETRY_COUNT, document.retryCount)
            .set(FIELD_NEXT_RETRY_AT, document.nextRetryAt)
            .set(FIELD_LAST_ERROR, document.lastError)
            .set(FIELD_PUBLISHED_AT, document.publishedAt)
            .set(FIELD_CLAIMED_AT, null)
            .set(FIELD_CLAIMED_BY, null)
    }

    private fun notificationCollection(): String {
        return mongoTemplate.getCollectionName(NotificationDocument::class.java)
    }

    private companion object {
        const val FIELD_ID = "_id"
        const val FIELD_NOTIFICATION_ID = "notificationId"
        const val FIELD_NOTIFICATION_STATUS = "status"
        const val FIELD_COUNT = "count"
        const val JOINED_NOTIFICATION = "notification"
        const val FIELD_RETRY_COUNT = "retryCount"
        const val FIELD_NEXT_RETRY_AT = "nextRetryAt"
        const val FIELD_LAST_ERROR = "lastError"
        const val FIELD_PUBLISHED_AT = "publishedAt"
        const val FIELD_CLAIMED_AT = "claimedAt"
        const val FIELD_CLAIMED_BY = "claimedBy"
    }
}

private const val FIELD_OUTBOX_STATUS = "outboxStatus"
private const val FIELD_CREATED_AT = "createdAt"

internal fun oldestCreatedQuery(statuses: Set<NotificationOutboxStatus>): Query {
    return Query(Criteria.where(FIELD_OUTBOX_STATUS).`in`(statuses.map { it.name }))
        .with(Sort.by(Sort.Order.asc(FIELD_CREATED_AT)))
        .limit(1)
}
