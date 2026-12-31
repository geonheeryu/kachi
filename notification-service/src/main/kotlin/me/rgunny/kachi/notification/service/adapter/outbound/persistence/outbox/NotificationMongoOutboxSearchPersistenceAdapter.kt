package me.rgunny.kachi.notification.service.adapter.outbound.persistence.outbox

import kotlinx.coroutines.reactor.awaitSingle
import me.rgunny.kachi.notification.application.port.outbound.outbox.NotificationOutboxSearchPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.outbox.model.NotificationOutboxSearchCursor
import me.rgunny.kachi.notification.application.port.outbound.outbox.model.NotificationOutboxSearchFilter
import me.rgunny.kachi.notification.domain.NotificationOutbox
import me.rgunny.kachi.notification.domain.NotificationOutboxStatus
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.stereotype.Repository

/**
 * 알림 outbox 검색의 MongoDB 구현.
 */
@Repository
class NotificationMongoOutboxSearchPersistenceAdapter(
    private val mongoTemplate: ReactiveMongoTemplate,
    private val mapper: NotificationOutboxDocumentMapper,
) : NotificationOutboxSearchPersistencePort {

    override suspend fun search(
        filter: NotificationOutboxSearchFilter,
        after: NotificationOutboxSearchCursor?,
        size: Int,
    ): List<NotificationOutbox> {
        return mongoTemplate.find(outboxSearchQuery(filter, after, size), NotificationOutboxDocument::class.java)
            .map(mapper::toDomain)
            .collectList()
            .awaitSingle()
    }
}

private const val FIELD_ID = "_id"
private const val FIELD_OUTBOX_STATUS = "outboxStatus"
private const val FIELD_CREATED_AT = "createdAt"

/**
 * outbox를 찾는 조건과 순서를 담은 조회를 만드는 함수.
 */
internal fun outboxSearchQuery(
    filter: NotificationOutboxSearchFilter,
    after: NotificationOutboxSearchCursor?,
    size: Int,
): Query {
    val period = Criteria.where(FIELD_CREATED_AT).gte(filter.from).lt(filter.until)
    val criteria = if (after == null) period else period.lte(after.createdAt)
    // 고르지 않은 상태도 모든 값을 나열(값마다 index를 순서대로 읽어 합치는 조건)
    val statuses = filter.statuses.ifEmpty { NotificationOutboxStatus.entries.toSet() }
    criteria.and(FIELD_OUTBOX_STATUS).`in`(statuses.map { it.name })

    if (after != null) {
        // 시각이 같은 행 가운데 이미 본 것을 뺌(or로 적으면 버려지는 후보 계획이 늘어나는 조건)
        criteria.norOperator(
            Criteria.where(FIELD_CREATED_AT).`is`(after.createdAt).and(FIELD_ID).gte(after.outboxId.id.toString()),
        )
    }

    return Query.query(criteria)
        .with(Sort.by(Sort.Direction.DESC, FIELD_CREATED_AT, FIELD_ID))
        .limit(size)
}
