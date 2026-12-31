package me.rgunny.kachi.collector.adapter.outbound.persistence.outbox

import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.collector.domain.outbox.CollectorOutbox
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxClaim
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxEventType
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxId
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxStatus
import org.springframework.data.annotation.Id
import org.springframework.data.mongodb.core.index.CompoundIndex
import org.springframework.data.mongodb.core.index.CompoundIndexes
import org.springframework.data.mongodb.core.mapping.Document

/**
 * outbox 행의 MongoDB Document.
 */
@Document(collection = "collector_outbox")
@CompoundIndexes(
    CompoundIndex(
        name = "ux_collector_outbox_event_key",
        def = "{'eventKey': 1}",
        unique = true
    ),
    CompoundIndex(
        name = "ix_collector_outbox_status_next_retry_at",
        def = "{'status': 1, 'nextRetryAt': 1}"
    ),
    CompoundIndex(
        name = "ix_collector_outbox_status_claimed_at",
        def = "{'status': 1, 'claimedAt': 1}"
    ),
    CompoundIndex(
        name = "ix_collector_outbox_status_created_at",
        def = "{'status': 1, 'createdAt': 1}"
    )
)
data class CollectorOutboxMongoDocument(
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

    fun toDomain(): CollectorOutbox {
        return CollectorOutbox.restore(
            id = CollectorOutboxId.of(id),
            eventType = CollectorOutboxEventType.valueOf(eventType),
            eventKey = eventKey,
            partitionKey = partitionKey,
            payload = payload,
            status = CollectorOutboxStatus.valueOf(status),
            retryCount = retryCount,
            nextRetryAt = nextRetryAt,
            lastError = lastError,
            publishedAt = publishedAt,
            claim = toClaim(),
            createdAt = createdAt,
            updatedAt = updatedAt
        )
    }

    private fun toClaim(): CollectorOutboxClaim? {
        if (claimedBy == null || claimedAt == null) {
            return null
        }

        return CollectorOutboxClaim(claimedBy = claimedBy, claimedAt = claimedAt)
    }

    companion object {

        fun fromDomain(outbox: CollectorOutbox): CollectorOutboxMongoDocument {
            return CollectorOutboxMongoDocument(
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
