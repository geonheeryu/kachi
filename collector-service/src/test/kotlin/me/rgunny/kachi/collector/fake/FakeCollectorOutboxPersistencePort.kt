package me.rgunny.kachi.collector.fake

import java.time.Instant
import java.time.temporal.ChronoUnit
import me.rgunny.kachi.collector.application.port.outbound.outbox.CollectorOutboxPersistencePort
import me.rgunny.kachi.collector.domain.outbox.CollectorOutbox
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxClaim
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxId
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxStatus

/**
 * outbox 저장소를 메모리로 대신하면서 조회 인자와 호출 순서를 남기는 fake.
 */
class FakeCollectorOutboxPersistencePort : CollectorOutboxPersistencePort {
    val outboxes: MutableMap<CollectorOutboxId, CollectorOutbox> = linkedMapOf()

    val publishableCalls: MutableList<Pair<Instant, Int>> = mutableListOf()
    val staleCalls: MutableList<Pair<Instant, Int>> = mutableListOf()
    val statusCalls: MutableList<Pair<CollectorOutboxStatus, Int>> = mutableListOf()
    val claimCalls: MutableList<Triple<CollectorOutboxId, String, Instant>> = mutableListOf()
    val recoverCalls: MutableList<CollectorOutbox> = mutableListOf()
    val finalizeCalls: MutableList<Pair<CollectorOutbox, CollectorOutboxClaim>> = mutableListOf()
    val callOrder: MutableList<String> = mutableListOf()

    /** 소유권을 잡는 결과를 정하는 함수(null이면 저장된 행을 발행 중으로 옮겨 돌려줌). */
    var claimResult: ((CollectorOutboxId) -> CollectorOutbox?)? = null
    var finalizeResult: Boolean = true

    /** 복구 저장의 성공 여부(`false`면 저장된 상태와 무관하게 실패). */
    var recoverResult: Boolean = true

    /** 호출 순서별 확정 실패(null 자리의 호출과 목록이 빈 뒤의 호출은 성공). */
    val finalizeFailures: ArrayDeque<Throwable?> = ArrayDeque()

    fun store(vararg outboxes: CollectorOutbox) {
        outboxes.forEach { this.outboxes[it.id] = it }
    }

    override suspend fun save(outbox: CollectorOutbox): CollectorOutbox {
        outboxes[outbox.id] = outbox

        return outbox
    }

    override suspend fun findById(id: CollectorOutboxId): CollectorOutbox? {
        return outboxes[id]
    }

    override suspend fun findPublishable(now: Instant, batchSize: Int): List<CollectorOutbox> {
        publishableCalls.add(now to batchSize)
        callOrder.add(CALL_PUBLISHABLE)

        return outboxes.values
            .filter { it.status == CollectorOutboxStatus.PENDING && !it.nextRetryAt.isAfter(now) }
            .sortedWith(compareBy({ it.nextRetryAt }, { it.createdAt }))
            .take(batchSize)
    }

    override suspend fun findStalePublishing(threshold: Instant, batchSize: Int): List<CollectorOutbox> {
        staleCalls.add(threshold to batchSize)
        callOrder.add(CALL_STALE)

        return outboxes.values
            .filter { it.status == CollectorOutboxStatus.PUBLISHING && it.claim!!.claimedAt.isBefore(threshold) }
            .sortedBy { it.claim!!.claimedAt }
            .take(batchSize)
    }

    override suspend fun findByStatus(status: CollectorOutboxStatus, batchSize: Int): List<CollectorOutbox> {
        statusCalls.add(status to batchSize)

        return outboxes.values
            .filter { it.status == status }
            .sortedWith(compareBy({ it.nextRetryAt }, { it.createdAt }))
            .take(batchSize)
    }

    override suspend fun findOldestCreatedAt(statuses: Set<CollectorOutboxStatus>): Instant? {
        return outboxes.values
            .filter { it.status in statuses }
            .minOfOrNull { it.createdAt }
    }

    override suspend fun countByStatus(status: CollectorOutboxStatus): Long {
        return outboxes.values.count { it.status == status }.toLong()
    }

    override suspend fun claimPublishing(id: CollectorOutboxId, claimedBy: String, now: Instant): CollectorOutbox? {
        claimCalls.add(Triple(id, claimedBy, now))
        callOrder.add(CALL_CLAIM)

        claimResult?.let { return it(id) }

        val stored = outboxes[id] ?: return null
        if (stored.status != CollectorOutboxStatus.PENDING || stored.nextRetryAt.isAfter(now)) {
            return null
        }

        val claimed = stored.markPublishing(now.truncatedTo(ChronoUnit.MILLIS), claimedBy)
        outboxes[id] = claimed

        return claimed
    }

    override suspend fun recoverDead(outbox: CollectorOutbox): Boolean {
        recoverCalls.add(outbox)

        if (!recoverResult) {
            return false
        }

        val stored = outboxes[outbox.id] ?: return false
        if (stored.status != CollectorOutboxStatus.DEAD) {
            return false
        }
        outboxes[outbox.id] = outbox

        return true
    }

    override suspend fun finalize(outbox: CollectorOutbox, expectedClaim: CollectorOutboxClaim): Boolean {
        finalizeCalls.add(outbox to expectedClaim)
        callOrder.add(CALL_FINALIZE)

        finalizeFailures.removeFirstOrNull()?.let { throw it }

        if (!finalizeResult) {
            return false
        }
        outboxes[outbox.id] = outbox

        return true
    }

    companion object {
        const val CALL_STALE = "stale"
        const val CALL_PUBLISHABLE = "publishable"
        const val CALL_CLAIM = "claim"
        const val CALL_FINALIZE = "finalize"
    }
}
