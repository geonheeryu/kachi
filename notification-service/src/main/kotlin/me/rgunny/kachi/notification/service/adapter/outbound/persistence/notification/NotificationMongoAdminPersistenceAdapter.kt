package me.rgunny.kachi.notification.service.adapter.outbound.persistence.notification

import kotlinx.coroutines.reactor.awaitSingle
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationAdminPersistencePort
import me.rgunny.kachi.notification.domain.NotificationHistory
import me.rgunny.kachi.notification.domain.NotificationId
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.stereotype.Repository

/**
 * 알림의 상태 전이 history를 읽는 운영 조회 MongoDB 구현.
 */
@Repository
class NotificationMongoAdminPersistenceAdapter(
    private val mongoTemplate: ReactiveMongoTemplate,
    private val notificationMapper: NotificationDocumentMapper,
) : NotificationAdminPersistencePort {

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
        const val FIELD_NOTIFICATION_ID = "notificationId"
        const val FIELD_CREATED_AT = "createdAt"
    }
}
