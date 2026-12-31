package me.rgunny.kachi.notification.service.adapter.outbound.persistence.notification

import java.time.Instant
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationRepublishPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.notification.model.StalledNotification
import me.rgunny.kachi.notification.application.port.outbound.notification.model.StalledNotificationCursor
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.NotificationOperation
import me.rgunny.kachi.notification.domain.NotificationOutbox
import me.rgunny.kachi.notification.domain.NotificationOutboxStatus
import me.rgunny.kachi.notification.domain.NotificationStatus
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.isMongoWriteConflict
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.operation.NotificationOperationDocumentMapper
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.outbox.NotificationOutboxDocument
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.outbox.NotificationOutboxDocumentMapper
import org.springframework.dao.DataAccessException
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.core.query.Update
import org.springframework.stereotype.Repository
import org.springframework.transaction.reactive.TransactionalOperator
import org.springframework.transaction.reactive.executeAndAwait

/**
 * 멈춘 알림의 조회와 재발행·종료 저장의 MongoDB 구현.
 */
@Repository
class NotificationMongoRepublishPersistenceAdapter(
    private val mongoTemplate: ReactiveMongoTemplate,
    private val notificationMapper: NotificationDocumentMapper,
    private val outboxMapper: NotificationOutboxDocumentMapper,
    private val operationMapper: NotificationOperationDocumentMapper,
    private val transactionalOperator: TransactionalOperator,
) : NotificationRepublishPersistencePort {

    override suspend fun findStalled(
        enteredBefore: Instant,
        after: StalledNotificationCursor?,
        limit: Int,
    ): List<StalledNotification> {
        val notifications = mongoTemplate.find(
            stalledQuery(enteredBefore, after, limit),
            NotificationDocument::class.java,
        )
            .collectList()
            .awaitSingle()
        if (notifications.isEmpty()) {
            return emptyList()
        }

        val ids = notifications.map { it.id }
        val republishCounts = findRepublishCounts(ids)
        val outboxes = findOutboxes(Criteria.where(FIELD_NOTIFICATION_ID).`in`(ids)).groupBy { it.notificationId }

        return notifications.map { document ->
            val ofNotification = outboxes[document.id].orEmpty()
            StalledNotification(
                notification = notificationMapper.toDomain(document),
                republishCount = republishCounts[document.id] ?: 0,
                unpublishedOutbox = chooseUnpublished(ofNotification),
                lastPublishedAt = ofNotification.mapNotNull { it.publishedAt }.maxOrNull(),
            )
        }
    }

    override suspend fun saveRequested(
        notification: Notification,
        previous: Notification,
        outbox: NotificationOutbox,
    ): Boolean {
        return saveInTransaction { updateRequested(notification, previous, outbox) }
    }

    override suspend fun saveRequested(
        notification: Notification,
        previous: Notification,
        outbox: NotificationOutbox,
        operation: NotificationOperation,
    ): Boolean {
        return saveInTransaction {
            val updated = updateRequested(notification, previous, outbox)
            if (updated) {
                mongoTemplate.insert(operationMapper.toDocument(operation)).awaitSingle()
            }
            updated
        }
    }

    override suspend fun saveExpired(notification: Notification, previous: Notification): Boolean {
        return saveInTransaction {
            val publishing = findOutboxesOf(previous.id).any { !it.isPublished() && !it.isDead() }
            if (publishing || !updateIfUnchanged(notification, previous)) {
                return@saveInTransaction false
            }
            insertUncommittedHistories(notification)
            true
        }
    }

    /**
     * 저장을 한 트랜잭션으로 묶고 write conflict를 false로 바꾸는 함수.
     *
     * write conflict는 조회한 뒤 다른 트랜잭션이 같은 알림이나 outbox를 바꿨다는 뜻이다.
     */
    private suspend fun saveInTransaction(save: suspend () -> Boolean): Boolean {
        return try {
            transactionalOperator.executeAndAwait { save() }
        } catch (exception: DataAccessException) {
            if (!exception.isMongoWriteConflict()) {
                throw exception
            }
            false
        }
    }

    private suspend fun updateRequested(
        notification: Notification,
        previous: Notification,
        outbox: NotificationOutbox,
    ): Boolean {
        // 1. 메시지를 만들 outbox가 이미 있거나, 되살릴 행이 다른 것이거나 이미 발행됐으면 아무것도 바꾸지 않는다.
        val outboxes = findOutboxesOf(previous.id)
        val unpublished = outboxes.filter { !it.isPublished() }
        val existing = outboxes.find { it.id == outbox.id.id.toString() }
        val revivable = existing != null && existing.isDead()
        val insertable = existing == null && unpublished.isEmpty()
        if (unpublished.any { !it.isDead() } || (!revivable && !insertable)) {
            return false
        }

        // 2. 알림이 조회한 때와 같을 때만 상태를 바꾼다.
        if (!updateIfUnchanged(notification, previous)) {
            return false
        }
        insertUncommittedHistories(notification)

        // 3. DEAD 행을 되살리거나 새 행을 넣는다.
        if (revivable) {
            reviveDeadOutbox(outbox)
        } else {
            mongoTemplate.insert(outboxMapper.toDocument(outbox)).awaitSingle()
        }

        return true
    }

    private suspend fun findRepublishCounts(notificationIds: List<String>): Map<String, Int> {
        val histories = mongoTemplate.find(
            Query.query(
                Criteria.where(FIELD_NOTIFICATION_ID).`in`(notificationIds)
                    .and(FIELD_TO_STATUS).`is`(NotificationStatus.REQUESTED.name),
            ),
            NotificationHistoryDocument::class.java,
        )
            .collectList()
            .awaitSingle()

        return histories.groupingBy { it.notificationId }.eachCount()
    }

    private suspend fun findOutboxesOf(notificationId: NotificationId): List<NotificationOutboxDocument> {
        return findOutboxes(Criteria.where(FIELD_NOTIFICATION_ID).`is`(notificationId.id.toString()))
    }

    private suspend fun findOutboxes(criteria: Criteria): List<NotificationOutboxDocument> {
        return mongoTemplate.find(Query.query(criteria), NotificationOutboxDocument::class.java)
            .collectList()
            .awaitSingle()
    }

    private suspend fun updateIfUnchanged(notification: Notification, previous: Notification): Boolean {
        val document = notificationMapper.toDocument(notification)
        val result = mongoTemplate.updateFirst(
            Query.query(
                Criteria.where(FIELD_ID).`is`(document.id)
                    .and(FIELD_STATUS).`is`(previous.status.name)
                    .and(FIELD_LAST_TRANSITION_AT).`is`(previous.lastTransitionAt),
            ),
            Update()
                .set(FIELD_STATUS, document.status)
                .set(FIELD_FAILURE_REASON, document.failureReason)
                .set(FIELD_UPDATED_AT, document.updatedAt)
                .set(FIELD_LAST_TRANSITION_AT, document.lastTransitionAt)
                .set(FIELD_DISPATCH_ATTEMPTS, document.dispatchAttempts),
            NotificationDocument::class.java,
        ).awaitSingle()

        return result.modifiedCount == 1L
    }

    private suspend fun reviveDeadOutbox(outbox: NotificationOutbox) {
        val document = outboxMapper.toDocument(outbox)
        val result = mongoTemplate.updateFirst(
            Query.query(
                Criteria.where(FIELD_ID).`is`(document.id)
                    .and(FIELD_OUTBOX_STATUS).`is`(NotificationOutboxStatus.DEAD.name),
            ),
            Update()
                .set(FIELD_OUTBOX_STATUS, document.outboxStatus)
                .set(FIELD_RETRY_COUNT, document.retryCount)
                .set(FIELD_NEXT_RETRY_AT, document.nextRetryAt)
                .set(FIELD_LAST_ERROR, document.lastError),
            NotificationOutboxDocument::class.java,
        ).awaitSingle()

        check(result.modifiedCount == 1L) { "DEAD outbox was not revived. outboxId=${document.id}" }
    }

    private suspend fun insertUncommittedHistories(notification: Notification) {
        notification.uncommittedHistories.forEach { history ->
            mongoTemplate.insert(notificationMapper.toHistoryDocument(history))
                .awaitSingle()
        }
    }

    private fun stalledQuery(enteredBefore: Instant, after: StalledNotificationCursor?, limit: Int): Query {
        val criteria = Criteria.where(FIELD_STATUS).`in`(STALLED_STATUSES)
        if (after == null) {
            criteria.and(FIELD_LAST_TRANSITION_AT).lt(enteredBefore)
        } else {
            criteria.and(FIELD_LAST_TRANSITION_AT).gte(after.lastTransitionAt).lt(enteredBefore)
                .orOperator(
                    Criteria.where(FIELD_LAST_TRANSITION_AT).gt(after.lastTransitionAt),
                    Criteria.where(FIELD_ID).gt(after.notificationId.id.toString()),
                )
        }

        return Query.query(criteria)
            .with(Sort.by(Sort.Order.asc(FIELD_LAST_TRANSITION_AT), Sort.Order.asc(FIELD_ID)))
            .limit(limit)
    }

    private fun chooseUnpublished(outboxes: List<NotificationOutboxDocument>): NotificationOutbox? {
        return outboxes.filter { !it.isPublished() }
            .minWithOrNull(compareBy({ it.isDead() }, { it.createdAt }))
            ?.let(outboxMapper::toDomain)
    }

    private fun NotificationOutboxDocument.isPublished(): Boolean {
        return outboxStatus == NotificationOutboxStatus.PUBLISHED.name
    }

    private fun NotificationOutboxDocument.isDead(): Boolean {
        return outboxStatus == NotificationOutboxStatus.DEAD.name
    }

    private companion object {
        val STALLED_STATUSES = Notification.STALLED_STATUSES.map { it.name }
        const val FIELD_ID = "_id"
        const val FIELD_STATUS = "status"
        const val FIELD_FAILURE_REASON = "failureReason"
        const val FIELD_UPDATED_AT = "updatedAt"
        const val FIELD_LAST_TRANSITION_AT = "lastTransitionAt"
        const val FIELD_DISPATCH_ATTEMPTS = "dispatchAttempts"
        const val FIELD_NOTIFICATION_ID = "notificationId"
        const val FIELD_TO_STATUS = "toStatus"
        const val FIELD_OUTBOX_STATUS = "outboxStatus"
        const val FIELD_RETRY_COUNT = "retryCount"
        const val FIELD_NEXT_RETRY_AT = "nextRetryAt"
        const val FIELD_LAST_ERROR = "lastError"
    }
}
