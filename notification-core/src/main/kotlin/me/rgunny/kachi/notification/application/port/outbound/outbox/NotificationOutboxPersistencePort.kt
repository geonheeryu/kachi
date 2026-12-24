package me.rgunny.kachi.notification.application.port.outbound.outbox

import java.time.Instant
import me.rgunny.kachi.notification.domain.NotificationOutbox
import me.rgunny.kachi.notification.domain.NotificationOutboxId

/**
 * 알림 outbox 영속화 port.
 *
 * 구현체는 PENDING outbox 조회와 PUBLISHING claim을 담당한다.
 * 다중 인스턴스 환경에서 claim은 반드시 저장소 수준의 CAS 조건으로 처리해야 한다.
 */
interface NotificationOutboxPersistencePort {

    suspend fun findById(outboxId: NotificationOutboxId): NotificationOutbox?

    /**
     * 자동 publish retry가 종료된 운영자 복구 대상 outbox 조회.
     */
    suspend fun findDead(batchSize: Int): List<NotificationOutbox>

    suspend fun findPublishable(now: Instant, batchSize: Int): List<NotificationOutbox>

    suspend fun claimPublishing(
        outboxId: NotificationOutboxId,
        claimedBy: String,
        now: Instant,
    ): NotificationOutbox?

    /**
     * visibility timeout을 넘긴 PUBLISHING outbox 조회.
     *
     * publisher 인스턴스가 claim 후 중단된 경우 recovery scheduler가 실패 처리 또는 재시도 대상으로 삼는다.
     */
    suspend fun findStalePublishing(
        threshold: Instant,
        batchSize: Int,
    ): List<NotificationOutbox>
}
