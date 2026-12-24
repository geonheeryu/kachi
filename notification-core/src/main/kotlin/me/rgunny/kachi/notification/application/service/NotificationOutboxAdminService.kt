package me.rgunny.kachi.notification.application.service

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.notification.application.port.inbound.outbox.NotificationOutboxAdminUseCase
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.DeadNotificationOutboxQuery
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.NotificationOutboxAdminResult
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.NotificationOutboxSummary
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.RecoverNotificationOutboxCommand
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.RecoverNotificationOutboxResult
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationRepublishPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.outbox.NotificationOutboxPersistencePort
import me.rgunny.kachi.notification.domain.NotificationStatus
import me.rgunny.kachi.notification.exception.InvalidNotificationStateException
import me.rgunny.kachi.notification.exception.NotificationNotFoundException
import me.rgunny.kachi.notification.exception.NotificationOutboxNotFoundException

/**
 * Outbox DEAD 운영 복구 application service.
 *
 * 복구는 Kafka publish를 직접 수행하지 않고 outbox를 PENDING으로, 그 알림을 REQUESTED로 되돌린다.
 * 실제 발행은 기존 PublishNotificationDispatchUseCase/scheduler가 담당해야
 * claim, retry, stale publishing 회수 규칙을 동일하게 적용할 수 있다.
 */
class NotificationOutboxAdminService(
    private val outboxPersistencePort: NotificationOutboxPersistencePort,
    private val notificationPersistencePort: NotificationPersistencePort,
    private val republishPersistencePort: NotificationRepublishPersistencePort,
    private val clock: Clock,
) : NotificationOutboxAdminUseCase {

    override suspend fun findDead(query: DeadNotificationOutboxQuery): NotificationOutboxAdminResult {
        val outboxes = outboxPersistencePort.findDead(query.batchSize)
            .map(NotificationOutboxSummary::from)

        return NotificationOutboxAdminResult(outboxes)
    }

    /**
     * 발행에 실패해 끝난 outbox와 그 알림을 다시 발행할 상태로 되돌리는 함수.
     *
     * 다른 메시지로 이미 진행된 알림의 outbox를 되살리면 발행 결과의 확정이 매 주기 예외로 끝난다(ADR 050).
     */
    override suspend fun recover(command: RecoverNotificationOutboxCommand): RecoverNotificationOutboxResult {
        // 1. 운영자가 선택한 outbox를 조회한다.
        val now = Instant.now(clock)
        val outbox = outboxPersistencePort.findById(command.outboxId)
            ?: throw NotificationOutboxNotFoundException(command.outboxId)

        // 2. domain 전이 규칙으로 DEAD outbox만 PENDING으로 되돌린다.
        val recovered = outbox.recoverToPending(now)

        // 3. 발행 실패로 멈춘 알림만 REQUESTED로 되돌린다.
        val notification = notificationPersistencePort.findById(outbox.notificationId)
            ?: throw NotificationNotFoundException(outbox.notificationId)
        if (notification.status != NotificationStatus.PUBLISH_FAILED) {
            throw InvalidNotificationStateException(
                notificationId = notification.id,
                currentStatus = notification.status,
                message = "outbox is recoverable only while its notification is PUBLISH_FAILED. " +
                    "outboxId=${outbox.id.id} notificationStatus=${notification.status}",
            )
        }
        val requested = notification.republishToRequested(now, OUTBOX_RECOVERY_REASON)

        // 4. 다음 scheduler tick에서 기존 outbox 발행 흐름을 다시 타도록 알림과 함께 저장한다.
        if (!republishPersistencePort.saveRequested(requested, previous = notification, outbox = recovered)) {
            throw InvalidNotificationStateException(
                notificationId = notification.id,
                currentStatus = null,
                message = "outbox or its notification was changed by another request. outboxId=${outbox.id.id}",
            )
        }

        return RecoverNotificationOutboxResult(
            outbox = NotificationOutboxSummary.from(recovered),
            recoveredAt = now,
        )
    }

    private companion object {
        const val OUTBOX_RECOVERY_REASON = "operator-outbox-recovery"
    }
}
