package me.rgunny.kachi.notification.service.adapter.outbound.persistence.notification

import java.util.regex.Pattern
import kotlinx.coroutines.reactor.awaitSingle
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationSearchPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.notification.model.NotificationSearchCursor
import me.rgunny.kachi.notification.application.port.outbound.notification.model.NotificationSearchFilter
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationChannel
import org.springframework.data.domain.Sort
import org.springframework.data.mongodb.core.ReactiveMongoTemplate
import org.springframework.data.mongodb.core.query.Criteria
import org.springframework.data.mongodb.core.query.Query
import org.springframework.stereotype.Repository

/**
 * 관리자의 알림 검색의 MongoDB 구현.
 */
@Repository
class NotificationMongoSearchPersistenceAdapter(
    private val mongoTemplate: ReactiveMongoTemplate,
    private val notificationMapper: NotificationDocumentMapper,
) : NotificationSearchPersistencePort {

    override suspend fun search(
        filter: NotificationSearchFilter,
        after: NotificationSearchCursor?,
        size: Int,
    ): List<Notification> {
        if (filter.searchedStatuses.isEmpty()) return emptyList()

        return mongoTemplate.find(searchQuery(filter, after, size), NotificationDocument::class.java)
            .map(notificationMapper::toDomain)
            .collectList()
            .awaitSingle()
    }
}

private const val FIELD_ID = "_id"
private const val FIELD_STATUS = "status"
private const val FIELD_CHANNEL = "channel"
private const val FIELD_RECIPIENT_ID = "recipientId"
private const val FIELD_REQUESTED_AT = "requestedAt"
private const val FIELD_FAILURE_REASON = "failureReason"
private const val FIELD_RESEND_COUNT = "resendCount"

/**
 * 알림을 찾는 조건, 순서, 쓸 index를 담은 조회를 만드는 함수.
 *
 * index를 정하지 않으면 MongoDB가 앞선 검색의 계획을 이어 써서, 맞는 알림이 있어도 기간 안의 알림을 모두 읽을 수 있다.
 * 정한 index가 DB에 없으면 조회가 실패한다.
 */
internal fun searchQuery(filter: NotificationSearchFilter, after: NotificationSearchCursor?, size: Int): Query {
    val channels = filter.channel?.let(::listOf) ?: NotificationChannel.entries
    val period = Criteria.where(FIELD_REQUESTED_AT).gte(filter.from).lt(filter.until)
    val criteria = if (after == null) period else period.lte(after.requestedAt)
    // 고르지 않은 상태와 채널도 모든 값을 나열(값마다 index를 순서대로 읽어 합치는 조건)
    criteria.and(FIELD_STATUS).`in`(filter.searchedStatuses.map { it.name })
        .and(FIELD_CHANNEL).`in`(channels.map { it.name })
    filter.recipientId?.let { criteria.and(FIELD_RECIPIENT_ID).`is`(it) }
    filter.failureReason?.let { criteria.and(FIELD_FAILURE_REASON).regex(Pattern.quote(it)) }
    if (filter.excludeResent) criteria.and(FIELD_RESEND_COUNT).`is`(0)

    if (after != null) {
        // 접수 시각이 같은 알림 가운데 이미 본 것을 뺌(or로 적으면 같은 index에서도 계획이 둘로 나뉘는 조건)
        criteria.norOperator(
            Criteria.where(FIELD_REQUESTED_AT).`is`(after.requestedAt)
                .and(FIELD_ID).gte(after.notificationId.id.toString()),
        )
    }

    return Query.query(criteria)
        .with(Sort.by(Sort.Direction.DESC, FIELD_REQUESTED_AT, FIELD_ID))
        .limit(size)
        .withHint(if (filter.recipientId == null) INDEX_STATUS_CHANNEL else INDEX_RECEIVED)
}
