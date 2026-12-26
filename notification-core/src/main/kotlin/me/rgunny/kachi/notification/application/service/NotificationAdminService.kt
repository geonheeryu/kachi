package me.rgunny.kachi.notification.application.service

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.notification.application.port.inbound.admin.NotificationAdminUseCase
import me.rgunny.kachi.notification.application.port.inbound.admin.model.UnresolvedNotificationQuery
import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationAdminResult
import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationHistoryQuery
import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationHistoryResult
import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationHistorySummary
import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationSummary
import me.rgunny.kachi.notification.application.port.inbound.admin.model.RecoverDeadNotificationCommand
import me.rgunny.kachi.notification.application.port.inbound.admin.model.RecoverDeadNotificationResult
import me.rgunny.kachi.notification.application.port.outbound.outbox.NotificationEventSerializer
import me.rgunny.kachi.notification.application.port.outbound.outbox.model.NotificationDispatchMessage
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationAdminPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationRepublishPersistencePort
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationOutbox
import me.rgunny.kachi.notification.domain.NotificationOutboxStatus
import me.rgunny.kachi.notification.exception.InvalidNotificationStateException
import me.rgunny.kachi.notification.exception.NotificationNotFoundException

/**
 * Notification 현재 상태의 운영 기능을 담당하는 application service.
 *
 * DEAD notification 복구는 Kafka를 직접 발행하지 않고 기존 publish scheduler 흐름을 재사용한다.
 */
class NotificationAdminService(
    private val notificationPersistencePort: NotificationPersistencePort,
    private val adminPersistencePort: NotificationAdminPersistencePort,
    private val republishPersistencePort: NotificationRepublishPersistencePort,
    private val eventSerializer: NotificationEventSerializer,
    private val policy: RequestNotificationPolicy,
    private val clock: Clock,
) : NotificationAdminUseCase {

    override suspend fun findUnresolved(query: UnresolvedNotificationQuery): NotificationAdminResult {
        val notifications = adminPersistencePort.findUnresolved(query.batchSize)
            .map(NotificationSummary::from)

        return NotificationAdminResult(notifications)
    }

    override suspend fun findHistories(query: NotificationHistoryQuery): NotificationHistoryResult {
        val histories = adminPersistencePort.findHistories(query.notificationId, query.batchSize)
            .map(NotificationHistorySummary::from)

        return NotificationHistoryResult(histories)
    }

    /**
     * DEAD notification을 REQUESTED로 되돌리고 dispatch outbox를 PENDING으로 두는 함수.
     *
     * 이미 채널에 나간 뒤 결과를 확정하지 못하고 끝난 알림은 sent 가드의 TTL이 지난 뒤 복구하면 다시 발송된다(ADR 050).
     */
    override suspend fun recoverDead(command: RecoverDeadNotificationCommand): RecoverDeadNotificationResult {
        // 1. 운영자가 선택한 notification 현재 상태를 조회한다.
        val now = Instant.now(clock)
        val notification = notificationPersistencePort.findById(command.notificationId)
            ?: throw NotificationNotFoundException(command.notificationId)

        // 2. domain 전이 규칙으로 DEAD만 REQUESTED로 되돌린다.
        val recovered = notification.recoverDeadToRequested(now, command.reason)

        // 3. 발행에 실패해 끝난 outbox가 있으면 되살리고, 없으면 새로 만든다.
        // 발행을 기다리거나 발행 중인 outbox가 있으면 그 발행이 끝난 뒤에 복구한다.
        val unpublished = republishPersistencePort.findUnpublishedOutbox(notification.id)
        if (unpublished != null && unpublished.outboxStatus != NotificationOutboxStatus.DEAD) {
            throw InvalidNotificationStateException(
                notificationId = notification.id,
                currentStatus = notification.status,
                message = "notification has an outbox still being published. " +
                    "notificationId=${notification.id.id} outboxId=${unpublished.id.id}",
            )
        }
        val outbox = unpublished?.recoverToPending(now) ?: newOutbox(recovered, now)

        // 4. Notification 상태, 상태 전이 history, outbox를 같은 저장 경계에서 확정한다.
        if (!republishPersistencePort.saveRequested(recovered, previous = notification, outbox = outbox)) {
            throw InvalidNotificationStateException(
                notificationId = recovered.id,
                currentStatus = null,
                message = "notification is not recoverable from DEAD. notificationId=${recovered.id.id}",
            )
        }

        // 5. 운영 API가 추적할 수 있도록 복구된 notification과 outbox 식별자를 반환한다.
        return RecoverDeadNotificationResult(
            notificationId = recovered.id,
            status = recovered.status,
            outboxId = outbox.id,
            recoveredAt = now,
        )
    }

    private fun newOutbox(notification: Notification, now: Instant): NotificationOutbox {
        return NotificationOutbox.create(
            notificationId = notification.id,
            topic = policy.dispatchTopic,
            partitionKey = notification.recipientId,
            eventPayload = eventSerializer.serializeDispatch(NotificationDispatchMessage.from(notification)),
            now = now,
        )
    }
}
