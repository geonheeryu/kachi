package me.rgunny.kachi.notification.application.service

import java.time.Clock
import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.notification.application.port.inbound.outbox.NotificationOutboxAdminUseCase
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.DeadNotificationOutboxQuery
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.NotificationOutboxAdminResult
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.NotificationOutboxSummary
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.RecoverNotificationOutboxCommand
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.RecoverNotificationOutboxResult
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationRepublishPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.outbox.NotificationOutboxPersistencePort
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationOperation
import me.rgunny.kachi.notification.domain.NotificationOutbox
import me.rgunny.kachi.notification.exception.InvalidNotificationStateException
import me.rgunny.kachi.notification.exception.NotificationNotFoundException
import me.rgunny.kachi.notification.exception.NotificationOutboxNotFoundException

/**
 * Outbox DEAD 운영 복구 application service.
 *
 * 복구는 Kafka publish를 직접 수행하지 않는다.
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

    override suspend fun recover(command: RecoverNotificationOutboxCommand): RecoverNotificationOutboxResult {
        return recover(command, OUTBOX_RECOVERY_REASON, Instant.now(clock)) { notification, requested, _, recovered ->
            republishPersistencePort.saveRequested(requested, previous = notification, outbox = recovered)
        }
    }

    override suspend fun recover(
        command: RecoverNotificationOutboxCommand,
        adminId: UUID,
        reason: String,
    ): RecoverNotificationOutboxResult {
        val now = Instant.now(clock)

        return recover(command, reason, now) { notification, requested, outbox, recovered ->
            republishPersistencePort.saveRequested(
                notification = requested,
                previous = notification,
                outbox = recovered,
                operation = NotificationOperation.recoverOutbox(outbox, recovered, adminId, reason, now),
            )
        }
    }

    /**
     * 발행에 실패해 끝난 outbox와 그 알림을 다시 발행할 상태로 되돌려 [save]로 저장하는 함수.
     *
     * broker가 받은 메시지를 relay가 실패로 확정한 outbox도 `DEAD`라, 그 알림은 이미 끝났을 수 있다(ADR 054).
     */
    private suspend fun recover(
        command: RecoverNotificationOutboxCommand,
        reason: String,
        now: Instant,
        save: suspend (
            previous: Notification,
            requested: Notification,
            deadOutbox: NotificationOutbox,
            recovered: NotificationOutbox,
        ) -> Boolean,
    ): RecoverNotificationOutboxResult {
        // 1. 운영자가 선택한 outbox를 조회한다.
        val outbox = outboxPersistencePort.findById(command.outboxId)
            ?: throw NotificationOutboxNotFoundException(command.outboxId)

        // 2. domain 전이 규칙으로 DEAD outbox만 PENDING으로 되돌린다.
        val recovered = outbox.recoverToPending(now)

        // 3. 아직 발송하지 못한 알림만 REQUESTED로 되돌린다.
        val notification = notificationPersistencePort.findById(outbox.notificationId)
            ?: throw NotificationNotFoundException(outbox.notificationId)
        if (!notification.canRepublish()) {
            throw InvalidNotificationStateException(
                notificationId = notification.id,
                currentStatus = notification.status,
                message = "outbox is recoverable only while its notification waits for dispatch. " +
                    "outboxId=${outbox.id.id} notificationStatus=${notification.status}",
            )
        }
        val requested = notification.republishToRequested(now, reason)

        // 4. 다음 scheduler tick에서 기존 outbox 발행 흐름을 다시 타도록 알림과 함께 저장한다.
        if (!save(notification, requested, outbox, recovered)) {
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
