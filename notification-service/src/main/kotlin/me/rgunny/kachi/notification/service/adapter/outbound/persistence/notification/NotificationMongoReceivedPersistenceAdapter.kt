package me.rgunny.kachi.notification.service.adapter.outbound.persistence.notification

import kotlinx.coroutines.reactor.awaitSingle
import me.rgunny.kachi.notification.application.port.outbound.notification.ReceivedNotificationPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.notification.model.ReceivedNotificationCursor
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationStatus
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.stereotype.Repository

/**
 * 수신자가 받은 알림 조회의 MongoDB 구현.
 */
@Repository
class NotificationMongoReceivedPersistenceAdapter(
    private val mongoTemplate: ReactiveMongoTemplate,
    private val notificationMapper: NotificationDocumentMapper
) : ReceivedNotificationPersistencePort {

    override suspend fun findReceived(
        recipientId: String,
        after: ReceivedNotificationCursor?,
        size: Int
    ): List<Notification> {
        return mongoTemplate.find(receivedQuery(recipientId, after, size), NotificationDocument::class.java)
            .map(notificationMapper::toDomain)
            .collectList()
            .awaitSingle()
    }

    companion object {

        private const val FIELD_RECIPIENT_ID = "recipientId"
        private const val FIELD_STATUS = "status"
        private const val FIELD_REQUESTED_AT = "requestedAt"
        private const val FIELD_ID = "_id"

        fun receivedQuery(recipientId: String, after: ReceivedNotificationCursor?, size: Int): Query {
            val criteria = Criteria.where(FIELD_RECIPIENT_ID).`is`(recipientId)
                .and(FIELD_STATUS).`is`(NotificationStatus.SENT.name)
            if (after != null) {
                criteria.and(FIELD_REQUESTED_AT).lte(after.requestedAt)
                    .orOperator(
                        Criteria.where(FIELD_REQUESTED_AT).lt(after.requestedAt),
                        Criteria.where(FIELD_ID).lt(after.notificationId.id.toString())
                    )
            }

            return Query.query(criteria)
                .with(Sort.by(Sort.Direction.DESC, FIELD_REQUESTED_AT, FIELD_ID))
                .limit(size)
        }
    }
}
