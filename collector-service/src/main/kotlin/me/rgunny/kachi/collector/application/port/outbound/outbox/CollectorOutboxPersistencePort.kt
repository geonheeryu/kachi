package me.rgunny.kachi.collector.application.port.outbound.outbox

import java.time.Instant
import me.rgunny.kachi.collector.domain.outbox.CollectorOutbox
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxClaim
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxId
import me.rgunny.kachi.collector.domain.outbox.CollectorOutboxStatus

/**
 * outbox 행 저장소 출력 포트.
 */
interface CollectorOutboxPersistencePort {

    suspend fun save(outbox: CollectorOutbox): CollectorOutbox

    suspend fun findById(id: CollectorOutboxId): CollectorOutbox?

    /**
     * 발행할 차례가 된 PENDING 행을 오래된 순으로 읽는 함수.
     */
    suspend fun findPublishable(now: Instant, batchSize: Int): List<CollectorOutbox>

    /**
     * [threshold]보다 오래 PUBLISHING에 머문 행을 읽는 함수.
     */
    suspend fun findStalePublishing(threshold: Instant, batchSize: Int): List<CollectorOutbox>

    /**
     * [status]의 행을 오래된 순으로 읽는 함수.
     */
    suspend fun findByStatus(status: CollectorOutboxStatus, batchSize: Int): List<CollectorOutbox>

    /**
     * [statuses]의 행 가운데 가장 이른 생성 시각(그런 행이 없으면 null)을 찾는 함수.
     */
    suspend fun findOldestCreatedAt(statuses: Set<CollectorOutboxStatus>): Instant?

    /**
     * 상태의 행을 모두 세는 함수.
     */
    suspend fun countByStatus(status: CollectorOutboxStatus): Long

    /**
     * 발행할 차례가 된 PENDING 행을 PUBLISHING으로 옮기고 소유권을 잡는 함수(잡지 못했으면 null).
     */
    suspend fun claimPublishing(id: CollectorOutboxId, claimedBy: String, now: Instant): CollectorOutbox?

    /**
     * 소유권이 [expectedClaim] 그대로일 때만 발행 결과를 확정하는 함수(확정하지 못했으면 false).
     *
     * [expectedClaim]의 점유 시각은 저장 정밀도로 잘린 값이라 [claimPublishing]이 돌려준 것을 그대로 넘겨야 한다.
     */
    suspend fun finalize(outbox: CollectorOutbox, expectedClaim: CollectorOutboxClaim): Boolean

    /**
     * DEAD 행일 때만 복구 결과를 저장하는 함수(저장하지 못했으면 false).
     */
    suspend fun recoverDead(outbox: CollectorOutbox): Boolean
}
