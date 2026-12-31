package me.rgunny.kachi.collector.domain.outbox

import java.time.Instant

/**
 * 발행해야 할 도메인 이벤트 1건과 그 발행 상태.
 */
class CollectorOutbox private constructor(
    val id: CollectorOutboxId,
    val eventType: CollectorOutboxEventType,
    val eventKey: String,
    val partitionKey: String,
    val payload: String,
    val status: CollectorOutboxStatus,
    val retryCount: Int,
    val nextRetryAt: Instant,
    val lastError: String?,
    val publishedAt: Instant?,
    val claim: CollectorOutboxClaim?,
    val createdAt: Instant,
    val updatedAt: Instant
) {
    companion object {

        fun create(
            eventType: CollectorOutboxEventType,
            eventKey: String,
            partitionKey: String,
            payload: String,
            now: Instant
        ): CollectorOutbox {
            require(eventKey.isNotBlank()) { "outbox eventKey는 비어 있을 수 없습니다" }
            require(partitionKey.isNotBlank()) { "outbox partitionKey는 비어 있을 수 없습니다" }
            require(payload.isNotBlank()) { "outbox payload는 비어 있을 수 없습니다" }

            return CollectorOutbox(
                id = CollectorOutboxId.newId(),
                eventType = eventType,
                eventKey = eventKey,
                partitionKey = partitionKey,
                payload = payload,
                status = CollectorOutboxStatus.PENDING,
                retryCount = 0,
                // 첫 tick이 바로 집어 가는 시각
                nextRetryAt = now,
                lastError = null,
                publishedAt = null,
                claim = null,
                createdAt = now,
                updatedAt = now
            )
        }

        fun restore(
            id: CollectorOutboxId,
            eventType: CollectorOutboxEventType,
            eventKey: String,
            partitionKey: String,
            payload: String,
            status: CollectorOutboxStatus,
            retryCount: Int,
            nextRetryAt: Instant,
            lastError: String?,
            publishedAt: Instant?,
            claim: CollectorOutboxClaim?,
            createdAt: Instant,
            updatedAt: Instant
        ): CollectorOutbox {
            require(eventKey.isNotBlank()) { "outbox eventKey는 비어 있을 수 없습니다" }
            require(partitionKey.isNotBlank()) { "outbox partitionKey는 비어 있을 수 없습니다" }
            require(payload.isNotBlank()) { "outbox payload는 비어 있을 수 없습니다" }
            require(retryCount >= 0) { "outbox retryCount는 0 이상이어야 합니다" }
            require(lastError == null || lastError.isNotBlank()) { "outbox lastError는 비어 있을 수 없습니다" }
            // claim은 PUBLISHING의 소유권이므로 상태와 반드시 함께 움직인다.
            require((status == CollectorOutboxStatus.PUBLISHING) == (claim != null)) {
                "outbox claim은 PUBLISHING 상태에서만 존재해야 합니다"
            }
            require(status != CollectorOutboxStatus.PUBLISHED || publishedAt != null) {
                "PUBLISHED outbox는 publishedAt을 가져야 합니다"
            }

            return CollectorOutbox(
                id = id,
                eventType = eventType,
                eventKey = eventKey,
                partitionKey = partitionKey,
                payload = payload,
                status = status,
                retryCount = retryCount,
                nextRetryAt = nextRetryAt,
                lastError = lastError,
                publishedAt = publishedAt,
                claim = claim,
                createdAt = createdAt,
                updatedAt = updatedAt
            )
        }
    }

    /**
     * 발행을 시작하며 소유권을 잡는 함수.
     */
    fun markPublishing(now: Instant, claimedBy: String): CollectorOutbox {
        check(status == CollectorOutboxStatus.PENDING) { "PENDING outbox만 발행을 시작할 수 있습니다: $status" }

        return transition(
            status = CollectorOutboxStatus.PUBLISHING,
            claim = CollectorOutboxClaim(claimedBy = claimedBy, claimedAt = now),
            updatedAt = now
        )
    }

    fun markPublished(now: Instant): CollectorOutbox {
        check(status == CollectorOutboxStatus.PUBLISHING) { "PUBLISHING outbox만 발행 완료할 수 있습니다: $status" }

        return transition(
            status = CollectorOutboxStatus.PUBLISHED,
            lastError = null,
            publishedAt = now,
            claim = null,
            updatedAt = now
        )
    }

    /**
     * 재시도 가능한 실패를 기록하고 다음 차례를 backoff만큼 미루는 함수.
     */
    fun recordFailure(
        reason: String,
        retryPolicy: CollectorOutboxRetryPolicy,
        now: Instant
    ): CollectorOutbox {
        check(status == CollectorOutboxStatus.PUBLISHING) { "PUBLISHING outbox만 실패를 기록할 수 있습니다: $status" }
        require(reason.isNotBlank()) { "outbox 실패 사유는 비어 있을 수 없습니다" }

        val attempts = retryCount + 1

        return transition(
            status = CollectorOutboxStatus.PENDING,
            retryCount = attempts,
            nextRetryAt = now.plus(retryPolicy.backoff(attempts)),
            lastError = reason,
            claim = null,
            updatedAt = now
        )
    }

    /**
     * 재시도해도 결과가 달라지지 않는 실패를 DEAD로 보내는 함수.
     */
    fun markDead(reason: String, now: Instant): CollectorOutbox {
        check(status == CollectorOutboxStatus.PUBLISHING) { "PUBLISHING outbox만 DEAD로 보낼 수 있습니다: $status" }
        require(reason.isNotBlank()) { "outbox 실패 사유는 비어 있을 수 없습니다" }

        return transition(
            status = CollectorOutboxStatus.DEAD,
            lastError = reason,
            claim = null,
            updatedAt = now
        )
    }

    /**
     * 운영자가 원인을 확인한 DEAD를 다시 발행 대상으로 되돌리는 함수.
     */
    fun recoverToPending(now: Instant): CollectorOutbox {
        check(status == CollectorOutboxStatus.DEAD) { "DEAD outbox만 복구할 수 있습니다: $status" }

        return transition(
            status = CollectorOutboxStatus.PENDING,
            retryCount = 0,
            nextRetryAt = now,
            lastError = null,
            publishedAt = null,
            claim = null,
            updatedAt = now
        )
    }

    private fun transition(
        status: CollectorOutboxStatus = this.status,
        retryCount: Int = this.retryCount,
        nextRetryAt: Instant = this.nextRetryAt,
        lastError: String? = this.lastError,
        publishedAt: Instant? = this.publishedAt,
        claim: CollectorOutboxClaim? = this.claim,
        updatedAt: Instant
    ): CollectorOutbox {
        return CollectorOutbox(
            id = id,
            eventType = eventType,
            eventKey = eventKey,
            partitionKey = partitionKey,
            payload = payload,
            status = status,
            retryCount = retryCount,
            nextRetryAt = nextRetryAt,
            lastError = lastError,
            publishedAt = publishedAt,
            claim = claim,
            createdAt = createdAt,
            updatedAt = updatedAt
        )
    }
}
