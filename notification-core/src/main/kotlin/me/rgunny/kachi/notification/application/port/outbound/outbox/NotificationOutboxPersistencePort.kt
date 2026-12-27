package me.rgunny.kachi.notification.application.port.outbound.outbox

import java.time.Instant
import me.rgunny.kachi.notification.domain.NotificationOutbox
import me.rgunny.kachi.notification.domain.NotificationOutboxId
import me.rgunny.kachi.notification.domain.NotificationOutboxStatus
import me.rgunny.kachi.notification.domain.NotificationStatus

/**
 * 알림 outbox 영속화 port.
 *
 * 구현체는 PENDING outbox 조회, PUBLISHING claim, 발행 결과 확정을 담당한다.
 * 다중 인스턴스 환경에서 claim은 반드시 저장소 수준의 CAS 조건으로 처리해야 한다.
 */
interface NotificationOutboxPersistencePort {

    suspend fun findById(outboxId: NotificationOutboxId): NotificationOutbox?

    /**
     * 자동 publish retry가 종료된 운영자 복구 대상 outbox 조회.
     */
    suspend fun findDead(batchSize: Int): List<NotificationOutbox>

    /** [statuses]의 행 가운데 가장 이른 생성 시각(그런 행이 없으면 null)을 찾는 함수. */
    suspend fun findOldestCreatedAt(statuses: Set<NotificationOutboxStatus>): Instant?

    /** 알림의 상태가 [notificationStatuses]인 DEAD 행의 수를 세는 함수. */
    suspend fun countDead(notificationStatuses: Set<NotificationStatus>): Long

    suspend fun findPublishable(now: Instant, batchSize: Int): List<NotificationOutbox>

    suspend fun claimPublishing(
        outboxId: NotificationOutboxId,
        claimedBy: String,
        now: Instant,
    ): NotificationOutbox?

    /**
     * 발행 결과를 outbox에 확정하는 함수.
     *
     * 저장된 행이 기대한 claim을 든 PUBLISHING일 때만 반영하고, 알림은 읽지도 쓰지도 않는다.
     *
     * @param outbox 전이가 끝난 outbox(발행 성공 또는 실패 기록의 결과)
     * @param expectedClaimedAt 전이 전 outbox가 들고 있던 claim 시각
     * @param expectedClaimedBy 전이 전 outbox가 들고 있던 claim 소유자
     * @return 반영했으면 true, 조건이 어긋나 아무것도 바꾸지 않았으면 false
     */
    suspend fun finalizePublishing(
        outbox: NotificationOutbox,
        expectedClaimedAt: Instant,
        expectedClaimedBy: String,
    ): Boolean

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
