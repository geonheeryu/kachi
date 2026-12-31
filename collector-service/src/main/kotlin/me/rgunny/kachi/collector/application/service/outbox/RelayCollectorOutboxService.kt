package me.rgunny.kachi.collector.application.service.outbox

import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.CancellationException
import me.rgunny.kachi.collector.application.exception.CollectorOutboxPublishException
import me.rgunny.kachi.collector.application.port.inbound.outbox.RelayCollectorOutboxUseCase
import me.rgunny.kachi.collector.application.port.inbound.outbox.model.RelayCollectorOutboxResult
import me.rgunny.kachi.collector.application.port.outbound.outbox.CollectorOutboxPersistencePort
import me.rgunny.kachi.collector.application.port.outbound.outbox.CollectorOutboxPublisherPort
import me.rgunny.kachi.collector.domain.outbox.CollectorOutbox
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxClaim
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxStatus
import org.slf4j.LoggerFactory

/**
 * 기록된 outbox 이벤트를 주기적으로 발행하고 그 결과를 확정하는 유스케이스.
 */
class RelayCollectorOutboxService(
    private val outboxPersistencePort: CollectorOutboxPersistencePort,
    private val publisherPort: CollectorOutboxPublisherPort,
    private val policy: CollectorOutboxRelayPolicy,
    private val clock: Clock
) : RelayCollectorOutboxUseCase {

    override suspend fun relay(): RelayCollectorOutboxResult {
        // 1. 조회 기준과 전이 시각을 한 tick 안에서 일치시키기 위해 시작 시각을 한 번만 읽는다.
        val now = Instant.now(clock)

        // 2. 발행 중에 멈춘 인스턴스가 남긴 행을 먼저 회수한다.
        val recovered = outboxPersistencePort.findStalePublishing(
            threshold = now.minus(policy.publishingVisibilityTimeout),
            batchSize = policy.batchSize
        ).mapNotNull { recoverStale(it, now) }

        // 3. 발행할 차례가 된 행의 소유권을 잡고 내보낸다.
        var claimedCount = 0
        val finalized = outboxPersistencePort.findPublishable(
            now = now,
            batchSize = policy.batchSize
        ).mapNotNull { outbox ->
            val claimed = claim(outbox, now) ?: return@mapNotNull null
            claimedCount += 1

            publish(claimed, now)
        }

        // 4. 이번 tick의 결과를 센다.
        return RelayCollectorOutboxResult(
            processed = claimedCount + recovered.size,
            published = finalized.count { it.status == CollectorOutboxStatus.PUBLISHED },
            retried = finalized.count { it.status == CollectorOutboxStatus.PENDING },
            dead = finalized.count { it.status == CollectorOutboxStatus.DEAD },
            staleRecovered = recovered.size,
            completedAt = Instant.now(clock)
        )
    }

    /**
     * 발행 시간을 넘긴 행에 실패를 기록해 다시 발행 대상으로 되돌리는 함수(되돌리지 못했으면 null).
     */
    private suspend fun recoverStale(outbox: CollectorOutbox, now: Instant): CollectorOutbox? {
        return catchingRow(outbox) {
            val claim = claimOf(outbox)
            val next = outbox.recordFailure(STALE_FAILURE_REASON, policy.retryPolicy, now)

            log.warn(
                "Recovering stale publishing outbox: id={}, claimedBy={}, claimedAt={}, status={}",
                outbox.id.value,
                claim.claimedBy,
                claim.claimedAt,
                next.status
            )

            finalize(next, claim)
        }
    }

    /**
     * 저장소의 조건부 쓰기로 소유권을 잡는 함수(잡지 못했으면 null).
     */
    private suspend fun claim(outbox: CollectorOutbox, now: Instant): CollectorOutbox? {
        return catchingRow(outbox) {
            val claimed = outboxPersistencePort.claimPublishing(outbox.id, policy.publisherId, now)
            if (claimed == null) {
                log.debug("Skipping outbox already taken by another relay: id={}", outbox.id.value)
            }

            claimed
        }
    }

    /**
     * 소유권을 잡은 행을 내보내고 그 결과를 확정하는 함수(확정하지 못했으면 null).
     */
    private suspend fun publish(outbox: CollectorOutbox, now: Instant): CollectorOutbox? {
        val next = try {
            publisherPort.publish(outbox)
            log.info(
                "Published outbox event: id={}, type={}, eventKey={}, retryCount={}",
                outbox.id.value,
                outbox.eventType,
                outbox.eventKey,
                outbox.retryCount
            )

            outbox.markPublished(now)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            failed(outbox, error, now)
        }

        return catchingRow(outbox) { finalize(next, claimOf(outbox)) }
    }

    private fun failed(outbox: CollectorOutbox, error: Exception, now: Instant): CollectorOutbox {
        val reason = reasonOf(error)

        if (error is CollectorOutboxPublishException && !error.retryable) {
            log.error(
                "Outbox event cannot be published and is moved to dead: id={}, type={}, retryCount={}, reason={}",
                outbox.id.value,
                outbox.eventType,
                outbox.retryCount,
                reason,
                error
            )

            return outbox.markDead(reason, now)
        }

        val next = outbox.recordFailure(reason, policy.retryPolicy, now)
        log.warn(
            "Outbox event publish failed and is scheduled for retry: id={}, type={}, retryCount={}, nextRetryAt={}, reason={}",
            outbox.id.value,
            outbox.eventType,
            next.retryCount,
            next.nextRetryAt,
            reason,
            error
        )

        return next
    }

    /**
     * 소유권이 그대로인 행의 결과를 저장하는 함수(소유권을 잃었으면 null).
     */
    private suspend fun finalize(outbox: CollectorOutbox, claim: CollectorOutboxClaim): CollectorOutbox? {
        if (outboxPersistencePort.finalize(outbox, claim)) {
            return outbox
        }

        log.warn(
            "Discarding outbox result because the claim was lost: id={}, claimedBy={}, claimedAt={}, status={}",
            outbox.id.value,
            claim.claimedBy,
            claim.claimedAt,
            outbox.status
        )

        return null
    }

    private fun claimOf(outbox: CollectorOutbox): CollectorOutboxClaim {
        return checkNotNull(outbox.claim) { "발행 중인 outbox에는 소유권이 있어야 합니다: ${outbox.id.value}" }
    }

    /**
     * 한 행의 저장소 실패가 tick 전체를 멈추지 않게 격리하는 함수(실패하면 null).
     */
    private suspend fun <T> catchingRow(outbox: CollectorOutbox, block: suspend () -> T): T? {
        return try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            log.error(
                "Outbox relay skipped a row after a storage failure: id={}, eventKey={}",
                outbox.id.value,
                outbox.eventKey,
                error
            )

            null
        }
    }

    /**
     * 예외를 outbox에 남길 실패 사유로 바꾸는 함수.
     */
    private fun reasonOf(error: Exception): String {
        return error.message?.takeIf { it.isNotBlank() }
            ?: error::class.simpleName?.takeIf { it.isNotBlank() }
            ?: UNKNOWN_FAILURE_REASON
    }

    private companion object {
        val log = LoggerFactory.getLogger(RelayCollectorOutboxService::class.java)

        const val STALE_FAILURE_REASON = "publishing-timeout"
        const val UNKNOWN_FAILURE_REASON = "publish-failed"
    }
}
