package me.rgunny.kachi.notification.service.adapter.outbound.persistence.dlt

import kotlinx.coroutines.reactor.awaitSingle
import me.rgunny.kachi.notification.application.port.outbound.dlt.NotificationDltMessageSearchPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.dlt.model.NotificationDltMessageSearchCursor
import me.rgunny.kachi.notification.application.port.outbound.dlt.model.NotificationDltMessageSearchFilter
import me.rgunny.kachi.notification.domain.NotificationDltMessage
import me.rgunny.kachi.notification.domain.NotificationDltMessageStatus
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.stereotype.Repository

/**
 * 발송 DLT 메시지 검색의 MongoDB 구현.
 */
@Repository
class NotificationMongoDltMessageSearchPersistenceAdapter(
    private val mongoTemplate: ReactiveMongoTemplate,
    private val mapper: NotificationDltMessageDocumentMapper,
) : NotificationDltMessageSearchPersistencePort {

    override suspend fun search(
        filter: NotificationDltMessageSearchFilter,
        after: NotificationDltMessageSearchCursor?,
        size: Int,
    ): List<NotificationDltMessage> {
        return mongoTemplate.find(dltMessageSearchQuery(filter, after, size), NotificationDltMessageDocument::class.java)
            .map(mapper::toDomain)
            .collectList()
            .awaitSingle()
    }
}

private const val FIELD_ID = "_id"
private const val FIELD_STATUS = "status"
private const val FIELD_DEAD_LETTERED_AT = "deadLetteredAt"

/**
 * DLT 메시지를 찾는 조건과 순서를 담은 조회를 만드는 함수.
 */
internal fun dltMessageSearchQuery(
    filter: NotificationDltMessageSearchFilter,
    after: NotificationDltMessageSearchCursor?,
    size: Int,
): Query {
    val period = Criteria.where(FIELD_DEAD_LETTERED_AT).gte(filter.from).lt(filter.until)
    val criteria = if (after == null) period else period.lte(after.deadLetteredAt)
    // 고르지 않은 상태도 모든 값을 나열(값마다 index를 순서대로 읽어 합치는 조건)
    val statuses = filter.statuses.ifEmpty { NotificationDltMessageStatus.entries.toSet() }
    criteria.and(FIELD_STATUS).`in`(statuses.map { it.name })

    if (after != null) {
        // 시각이 같은 행 가운데 이미 본 것을 뺌(or로 적으면 버려지는 후보 계획이 늘어나는 조건)
        criteria.norOperator(
            Criteria.where(FIELD_DEAD_LETTERED_AT).`is`(after.deadLetteredAt).and(FIELD_ID).gte(after.messageId.id.toString()),
        )
    }

    return Query.query(criteria)
        .with(Sort.by(Sort.Direction.DESC, FIELD_DEAD_LETTERED_AT, FIELD_ID))
        .limit(size)
}
