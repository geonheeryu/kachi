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
