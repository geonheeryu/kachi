package me.rgunny.kachi.notification.service.adapter.outbound.persistence.notification

import kotlinx.coroutines.reactor.awaitSingle
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationResendPersistencePort
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationOutbox
import me.rgunny.kachi.notification.domain.ResentNotification
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.outbox.NotificationOutboxDocumentMapper
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.retryOnWriteConflict
import org.springframework.dao.DuplicateKeyException
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.data.mongodb.core.query.Update
import org.springframework.stereotype.Repository
import org.springframework.transaction.reactive.TransactionalOperator
import org.springframework.transaction.reactive.executeAndAwait

/**
 * 운영자 재발송 저장의 MongoDB 구현.
 */
@Repository
class NotificationMongoResendPersistenceAdapter(
    private val mongoTemplate: ReactiveMongoTemplate,
    private val notificationMapper: NotificationDocumentMapper,
    private val outboxMapper: NotificationOutboxDocumentMapper,
    private val transactionalOperator: TransactionalOperator,
) : NotificationResendPersistencePort {

    override suspend fun saveResent(resent: ResentNotification, outbox: NotificationOutbox): Boolean {
        return try {
            retryOnWriteConflict { saveInTransaction(resent, outbox) }
        } catch (_: DuplicateKeyException) {
            // 같은 순번의 requestId를 먼저 저장한 다른 재발송
            false
        }
    }

    private suspend fun saveInTransaction(resent: ResentNotification, outbox: NotificationOutbox): Boolean {
        return transactionalOperator.executeAndAwait { transaction ->
            mongoTemplate.insert(notificationMapper.toDocument(resent.created)).awaitSingle()
            mongoTemplate.insert(outboxMapper.toDocument(outbox)).awaitSingle()

            // 원래 알림은 worker도 바꾸므로 마지막에 고쳐 겹치는 시간을 줄인다.
            val counted = updateResendCount(resent.original)
            if (!counted) {
                transaction.setRollbackOnly()
            }
            counted
        }
    }

    private suspend fun updateResendCount(original: Notification): Boolean {
        val result = mongoTemplate.updateFirst(
            Query.query(
                Criteria.where(FIELD_ID).`is`(original.id.id.toString())
                    .and(FIELD_RESEND_COUNT).`is`(original.resendCount - 1),
            ),
            Update()
                .set(FIELD_RESEND_COUNT, original.resendCount)
                .set(FIELD_UPDATED_AT, original.updatedAt),
            NotificationDocument::class.java,
        ).awaitSingle()

        return result.modifiedCount == 1L
    }

    private companion object {
        const val FIELD_ID = "_id"
        const val FIELD_RESEND_COUNT = "resendCount"
        const val FIELD_UPDATED_AT = "updatedAt"
    }
}
