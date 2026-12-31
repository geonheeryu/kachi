package me.rgunny.kachi.notification.application.service.admin

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.notification.application.port.inbound.admin.ResendNotificationUseCase
import me.rgunny.kachi.notification.application.port.inbound.admin.model.ResendNotificationCommand
import me.rgunny.kachi.notification.application.port.inbound.admin.model.ResendNotificationResult
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationResendPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.outbox.NotificationEventSerializer
import me.rgunny.kachi.notification.application.port.outbound.outbox.model.NotificationDispatchMessage
import me.rgunny.kachi.notification.application.service.RequestNotificationPolicy
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.NotificationOperation
import me.rgunny.kachi.notification.domain.NotificationOutbox
import me.rgunny.kachi.notification.exception.NotificationNotFoundException
import me.rgunny.kachi.notification.exception.NotificationResendCountMismatchException

/**
 * 운영자 재발송을 새 알림으로 접수하는 application service.
 */
class ResendNotificationService(
    private val notificationPersistencePort: NotificationPersistencePort,
    private val resendPersistencePort: NotificationResendPersistencePort,
    private val eventSerializer: NotificationEventSerializer,
    private val policy: RequestNotificationPolicy,
    private val clock: Clock,
) : ResendNotificationUseCase {

    override suspend fun resend(command: ResendNotificationCommand, adminId: UUID): ResendNotificationResult {
        // 1. 운영자가 본 횟수와 저장된 횟수를 비교한다.
        val now = Instant.now(clock)
        val notification = findNotification(command.notificationId)
        if (notification.resendCount != command.seenResendCount) {
            throw NotificationResendCountMismatchException(notification.id, notification.resendCount)
        }

        // 2. 새 알림, outbox, 원래 알림의 횟수, 조작 기록을 함께 저장한다.
        val resent = notification.resend(now, command.reason)
        val operation = NotificationOperation.resend(resent, adminId)
        if (!resendPersistencePort.saveResent(resent, newOutbox(resent.created, now, command.publishDelay), operation)) {
            throw NotificationResendCountMismatchException(
                notificationId = notification.id,
                currentResendCount = findNotification(notification.id).resendCount,
            )
        }

        return ResendNotificationResult(
            notificationId = resent.created.id,
            originalId = resent.original.id,
            resendCount = resent.original.resendCount,
            requestedAt = now,
        )
    }

    private suspend fun findNotification(notificationId: NotificationId): Notification {
        return notificationPersistencePort.findById(notificationId)
            ?: throw NotificationNotFoundException(notificationId)
    }

    private fun newOutbox(notification: Notification, now: Instant, publishDelay: Duration): NotificationOutbox {
        return NotificationOutbox.create(
            notificationId = notification.id,
            topic = policy.dispatchTopic,
            partitionKey = notification.recipientId,
            eventPayload = eventSerializer.serializeDispatch(NotificationDispatchMessage.from(notification)),
            now = now,
            firstPublishAt = now.plus(publishDelay),
        )
    }
}
