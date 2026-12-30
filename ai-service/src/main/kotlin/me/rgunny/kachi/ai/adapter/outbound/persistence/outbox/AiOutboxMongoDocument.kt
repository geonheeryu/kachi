package me.rgunny.kachi.ai.adapter.outbound.persistence.outbox

import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.ai.domain.outbox.AiOutbox
import me.rgunny.kachi.ai.domain.outbox.AiOutboxClaim
import me.rgunny.kachi.ai.domain.outbox.AiOutboxEventType
import me.rgunny.kachi.ai.domain.outbox.AiOutboxId
import me.rgunny.kachi.ai.domain.outbox.AiOutboxStatus
import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.index.CompoundIndex
import org.springframework.data.mongodb.core.index.CompoundIndexes
import org.springframework.data.mongodb.core.mapping.Document

/**
 * outbox 행의 MongoDB Document.
 *
 * eventKey unique index가 "이벤트 하나당 행 하나" 계약을 보장한다.
 * eventType과 claimedAt이 든 index는 relay가 매 tick 도는 조회(발행 대상, 회수 대상)에 쓰인다.
 * status와 nextRetryAt index는 상태별 목록의 조회에, createdAt index는 가장 오래된 미발행 행의 조회에 쓰인다.
 *
 * 소유자와 점유 시각은 문서에서 두 필드로 흩어지고 도메인에서 [AiOutboxClaim] 하나로 합쳐진다.
 * 한쪽만 채워진 문서는 도메인 복원에서 걸러진다.
 */
@Document(collection = "ai_outbox")
@CompoundIndexes(
    CompoundIndex(
        name = "ux_ai_outbox_event_key",
        def = "{'eventKey': 1}",
        unique = true
    ),
    CompoundIndex(
        name = "ix_ai_outbox_status_next_retry_at",
        def = "{'status': 1, 'nextRetryAt': 1}"
    ),
    CompoundIndex(
        name = "ix_ai_outbox_status_event_type_next_retry_at_created_at",
        def = "{'status': 1, 'eventType': 1, 'nextRetryAt': 1, 'createdAt': 1}"
    ),
    CompoundIndex(
        name = "ix_ai_outbox_status_claimed_at",
        def = "{'status': 1, 'claimedAt': 1}"
    ),
    CompoundIndex(
        name = "ix_ai_outbox_status_created_at",
        def = "{'status': 1, 'createdAt': 1}"
    )
)
data class AiOutboxMongoDocument(
    @Id
    val id: UUID,
    val eventType: String,
    val eventKey: String,
    val partitionKey: String,
    val payload: String,
    val status: String,
    val retryCount: Int,
    val nextRetryAt: Instant,
    val lastError: String?,
    val publishedAt: Instant?,
    val claimedBy: String?,
    val claimedAt: Instant?,
    val createdAt: Instant,
    val updatedAt: Instant
) {

    fun toDomain(): AiOutbox {
        return AiOutbox.restore(
            id = AiOutboxId.of(id),
            eventType = AiOutboxEventType.valueOf(eventType),
            eventKey = eventKey,
            partitionKey = partitionKey,
            payload = payload,
            status = AiOutboxStatus.valueOf(status),
            retryCount = retryCount,
            nextRetryAt = nextRetryAt,
            lastError = lastError,
            publishedAt = publishedAt,
            claim = toClaim(),
            createdAt = createdAt,
            updatedAt = updatedAt
        )
    }

    private fun toClaim(): AiOutboxClaim? {
        if (claimedBy == null || claimedAt == null) {
            return null
        }

        return AiOutboxClaim(claimedBy = claimedBy, claimedAt = claimedAt)
    }

    companion object {

        fun fromDomain(outbox: AiOutbox): AiOutboxMongoDocument {
            return AiOutboxMongoDocument(
                id = outbox.id.value,
                eventType = outbox.eventType.name,
                eventKey = outbox.eventKey,
                partitionKey = outbox.partitionKey,
                payload = outbox.payload,
                status = outbox.status.name,
                retryCount = outbox.retryCount,
                nextRetryAt = outbox.nextRetryAt,
                lastError = outbox.lastError,
                publishedAt = outbox.publishedAt,
                claimedBy = outbox.claim?.claimedBy,
                claimedAt = outbox.claim?.claimedAt,
                createdAt = outbox.createdAt,
                updatedAt = outbox.updatedAt
            )
        }
    }
}
