package me.rgunny.kachi.notification.service.adapter.outbound.persistence.notification

import kotlinx.coroutines.reactor.awaitSingle
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationAdminPersistencePort
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationHistory
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.NotificationStatus
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.notification.NotificationDocument
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.notification.NotificationDocumentMapper
import me.rgunny.kachi.notification.service.adapter.outbound.persistence.notification.NotificationHistoryDocument
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.stereotype.Repository

/**
 * 운영자가 확인할 알림과 상태 전이 history의 운영 조회 MongoDB 구현.
 */
@Repository
class NotificationMongoAdminPersistenceAdapter(
    private val mongoTemplate: ReactiveMongoTemplate,
    private val notificationMapper: NotificationDocumentMapper,
) : NotificationAdminPersistencePort {

    override suspend fun findUnresolved(batchSize: Int): List<Notification> {
        return mongoTemplate.find(
            Query.query(Criteria.where(FIELD_STATUS).`in`(UNRESOLVED_STATUSES).and(FIELD_RESEND_COUNT).`is`(0))
                .with(Sort.by(Sort.Direction.DESC, FIELD_UPDATED_AT))
                .limit(batchSize),
            NotificationDocument::class.java,
        )
            .map(notificationMapper::toDomain)
            .collectList()
            .awaitSingle()
    }

    override suspend fun findHistories(
        notificationId: NotificationId,
        batchSize: Int,
    ): List<NotificationHistory> {
        return mongoTemplate.find(
            Query.query(Criteria.where(FIELD_NOTIFICATION_ID).`is`(notificationId.id.toString()))
                .with(Sort.by(Sort.Direction.ASC, FIELD_CREATED_AT))
                .limit(batchSize),
            NotificationHistoryDocument::class.java,
        )
            .map(notificationMapper::toHistoryDomain)
            .collectList()
            .awaitSingle()
    }

    private companion object {
        val UNRESOLVED_STATUSES = listOf(NotificationStatus.DEAD.name, NotificationStatus.OUTCOME_UNKNOWN.name)
        const val FIELD_STATUS = "status"
        const val FIELD_RESEND_COUNT = "resendCount"
        const val FIELD_UPDATED_AT = "updatedAt"
        const val FIELD_NOTIFICATION_ID = "notificationId"
        const val FIELD_CREATED_AT = "createdAt"
    }
}
