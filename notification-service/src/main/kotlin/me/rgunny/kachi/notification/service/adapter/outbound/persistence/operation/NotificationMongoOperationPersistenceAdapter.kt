package me.rgunny.kachi.notification.service.adapter.outbound.persistence.operation

import kotlinx.coroutines.reactor.awaitSingle
import me.rgunny.kachi.notification.application.port.outbound.operation.NotificationOperationPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.operation.model.NotificationOperationCursor
import me.rgunny.kachi.notification.application.port.outbound.operation.model.NotificationOperationFilter
import me.rgunny.kachi.notification.domain.NotificationOperation
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.stereotype.Repository

/**
 * 조작 기록 조회의 MongoDB 구현.
 */
@Repository
class NotificationMongoOperationPersistenceAdapter(
    private val mongoTemplate: ReactiveMongoTemplate,
    private val mapper: NotificationOperationDocumentMapper,
) : NotificationOperationPersistencePort {

    override suspend fun find(
        filter: NotificationOperationFilter,
        after: NotificationOperationCursor?,
        size: Int,
    ): List<NotificationOperation> {
        return mongoTemplate.find(operationQuery(filter, after, size), NotificationOperationDocument::class.java)
            .map(mapper::toDomain)
            .collectList()
            .awaitSingle()
    }
}

private const val FIELD_ID = "_id"
private const val FIELD_TYPE = "type"
private const val FIELD_OPERATED_AT = "operatedAt"

internal fun operationQuery(
    filter: NotificationOperationFilter,
    after: NotificationOperationCursor?,
    size: Int,
): Query {
    val period = Criteria.where(FIELD_OPERATED_AT).gte(filter.from).lt(filter.until)
    val criteria = if (after == null) period else period.lte(after.operatedAt)
    filter.type?.let { criteria.and(FIELD_TYPE).`is`(it.name) }

    if (after != null) {
        criteria.orOperator(
            Criteria.where(FIELD_OPERATED_AT).lt(after.operatedAt),
            Criteria.where(FIELD_ID).lt(after.operationId.id.toString()),
        )
    }

    return Query.query(criteria)
        .with(Sort.by(Sort.Direction.DESC, FIELD_OPERATED_AT, FIELD_ID))
        .limit(size)
}
