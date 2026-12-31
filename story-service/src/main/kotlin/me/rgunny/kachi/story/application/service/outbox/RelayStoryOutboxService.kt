package me.rgunny.kachi.story.application.service.outbox

import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.CancellationException
import me.rgunny.kachi.story.application.exception.StoryOutboxPublishException
import me.rgunny.kachi.story.application.port.inbound.outbox.RelayStoryOutboxUseCase
import me.rgunny.kachi.story.application.port.inbound.outbox.model.RelayStoryOutboxResult
import me.rgunny.kachi.story.application.port.outbound.outbox.StoryOutboxPersistencePort
import me.rgunny.kachi.story.application.port.outbound.outbox.StoryOutboxPublisherPort
import me.rgunny.kachi.story.domain.outbox.StoryOutbox
import me.rgunny.kachi.story.domain.outbox.StoryOutboxClaim
import me.rgunny.kachi.story.domain.outbox.StoryOutboxEventType
import me.rgunny.kachi.story.domain.outbox.StoryOutboxStatus
import org.slf4j.LoggerFactory

/**
 * 기록된 outbox 이벤트를 주기적으로 발행하고 그 결과를 확정하는 유스케이스.
 */
class RelayStoryOutboxService(
    private val outboxPersistencePort: StoryOutboxPersistencePort,
    private val publisherPort: StoryOutboxPublisherPort,
    private val policy: StoryOutboxRelayPolicy,
    private val clock: Clock
) : RelayStoryOutboxUseCase {

    override suspend fun relay(): RelayStoryOutboxResult {
        // 1. 회수와 발행 대상을 고르는 기준은 tick의 시작 시각이다.
        val now = Instant.now(clock)

        // 2. 발행 중에 멈춘 인스턴스가 남긴 행을 먼저 회수한다.
        val recovered = outboxPersistencePort.findStalePublishing(
            threshold = now.minus(policy.publishingVisibilityTimeout),
            batchSize = policy.batchSize
        ).mapNotNull { recoverStale(it, now) }

        // 3. 이벤트 종류마다 발행할 차례가 된 행의 소유권을 잡고 내보낸다.
        val attempts = StoryOutboxEventType.entries.flatMap { publishDue(it, now) }
        val finalized = attempts.filterNotNull()

        // 4. 이번 tick의 결과를 센다.
        return RelayStoryOutboxResult(
            processed = attempts.size + recovered.size,
            published = finalized.count { it.status == StoryOutboxStatus.PUBLISHED },
            retried = finalized.count { it.status == StoryOutboxStatus.PENDING },
            dead = finalized.count { it.status == StoryOutboxStatus.DEAD },
            staleRecovered = recovered.size,
            completedAt = Instant.now(clock)
        )
    }

    /**
     * 발행 시간을 넘긴 행에 실패를 기록해 다시 발행 대상으로 되돌리는 함수.
     */
    private suspend fun recoverStale(outbox: StoryOutbox, now: Instant): StoryOutbox? {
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
     * 한 종류의 차례가 된 행을 내보내고, 소유권을 잡은 행마다 확정한 결과를 모으는 함수(확정하지 못한 행은 null).
     */
    private suspend fun publishDue(eventType: StoryOutboxEventType, now: Instant): List<StoryOutbox?> {
        val attempts = mutableListOf<StoryOutbox?>()

        for (outbox in outboxPersistencePort.findPublishable(eventType, now, policy.batchSize)) {
            val claimed = claim(outbox) ?: continue
            val published = publish(claimed)
            attempts.add(catchingRow(claimed) { finalize(published, claimOf(claimed)) })

            if (published.status == StoryOutboxStatus.PENDING) break
        }

        return attempts
    }

    /**
     * 행을 발행할 소유권을 잡는 함수(잡지 못했으면 null).
     */
    private suspend fun claim(outbox: StoryOutbox): StoryOutbox? {
        return catchingRow(outbox) {
            val claimed = outboxPersistencePort.claimPublishing(outbox.id, policy.publisherId, Instant.now(clock))
            if (claimed == null) {
                log.debug("Skipping outbox already taken by another relay: id={}", outbox.id.value)
            }

            claimed
        }
    }

    /**
     * 소유권을 잡은 행을 내보내고 그 결과로 전이한 행을 만드는 함수.
     */
    private suspend fun publish(outbox: StoryOutbox): StoryOutbox {
        return try {
            publisherPort.publish(outbox)
            log.info(
                "Published outbox event: id={}, type={}, eventKey={}, retryCount={}",
                outbox.id.value,
                outbox.eventType,
                outbox.eventKey,
                outbox.retryCount
            )

            outbox.markPublished(Instant.now(clock))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            failed(outbox, error)
        }
    }

    private fun failed(outbox: StoryOutbox, error: Exception): StoryOutbox {
        val now = Instant.now(clock)
        val reason = reasonOf(error)

        if (error is StoryOutboxPublishException && !error.retryable) {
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
    private suspend fun finalize(outbox: StoryOutbox, claim: StoryOutboxClaim): StoryOutbox? {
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

    private fun claimOf(outbox: StoryOutbox): StoryOutboxClaim {
        return checkNotNull(outbox.claim) { "발행 중인 outbox에는 소유권이 있어야 합니다: ${outbox.id.value}" }
    }

    /**
     * 한 행의 저장소 실패가 tick 전체를 멈추지 않게 격리하는 함수(실패하면 null).
     */
    private suspend fun <T> catchingRow(outbox: StoryOutbox, block: suspend () -> T): T? {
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
        val log = LoggerFactory.getLogger(RelayStoryOutboxService::class.java)

        const val STALE_FAILURE_REASON = "publishing-timeout"
        const val UNKNOWN_FAILURE_REASON = "publish-failed"
    }
}
