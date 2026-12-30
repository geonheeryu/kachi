package me.rgunny.kachi.notification.service.adapter.outbound.persistence.notification

import java.time.Instant
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationBacklogPersistencePort
import me.rgunny.kachi.notification.domain.NotificationStatus
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.stereotype.Repository

/** 알림 대기 현황 조회의 MongoDB 구현. */
@Repository
class NotificationMongoBacklogPersistenceAdapter(
    private val mongoTemplate: ReactiveMongoTemplate,
) : NotificationBacklogPersistencePort {

    override suspend fun countByStatus(status: NotificationStatus): Long {
        return mongoTemplate.count(notificationStatusQuery(status), NotificationDocument::class.java)
            .awaitSingle()
    }

    override suspend fun countNotResent(status: NotificationStatus): Long {
        return mongoTemplate.count(notResentQuery(status), NotificationDocument::class.java)
            .awaitSingle()
    }

    override suspend fun findOldestTransitionAt(status: NotificationStatus): Instant? {
        return mongoTemplate.findOne(oldestTransitionQuery(status), NotificationDocument::class.java)
            .awaitSingleOrNull()
            ?.lastTransitionAt
    }
}

private const val FIELD_STATUS = "status"
private const val FIELD_RESEND_COUNT = "resendCount"
private const val FIELD_LAST_TRANSITION_AT = "lastTransitionAt"

internal fun notificationStatusQuery(status: NotificationStatus): Query {
    return Query(Criteria.where(FIELD_STATUS).`is`(status.name))
}

internal fun notResentQuery(status: NotificationStatus): Query {
    return notificationStatusQuery(status).addCriteria(Criteria.where(FIELD_RESEND_COUNT).`is`(0))
}

internal fun oldestTransitionQuery(status: NotificationStatus): Query {
    return notificationStatusQuery(status)
        .with(Sort.by(Sort.Order.asc(FIELD_LAST_TRANSITION_AT)))
        .limit(1)
}
