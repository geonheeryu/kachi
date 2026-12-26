package me.rgunny.kachi.notification.application.service

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.notification.application.port.inbound.request.RequestNotificationUseCase
import me.rgunny.kachi.notification.application.port.inbound.request.model.RequestNotificationCommand
import me.rgunny.kachi.notification.application.port.inbound.request.model.RequestNotificationResult
import me.rgunny.kachi.notification.application.port.outbound.idempotency.NotificationDeduplicationPort
import me.rgunny.kachi.notification.application.port.outbound.outbox.NotificationEventSerializer
import me.rgunny.kachi.notification.application.port.outbound.outbox.model.NotificationDispatchMessage
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationRequestPersistencePort
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationOutbox
import me.rgunny.kachi.notification.exception.NotificationRequestInProgressException

/**
 * 외부 알림 요청 접수 application service.
 */
class RequestNotificationService(
    private val notificationPersistencePort: NotificationPersistencePort,
    private val requestPersistencePort: NotificationRequestPersistencePort,
    private val deduplicationPort: NotificationDeduplicationPort,
    private val eventSerializer: NotificationEventSerializer,
    private val policy: RequestNotificationPolicy,
    private val clock: Clock,
) : RequestNotificationUseCase {

    override suspend fun request(command: RequestNotificationCommand): RequestNotificationResult {
        // 1. requestId를 멱등키로 사용해 중복 요청을 판별한다.
        val dedupeKey = requestDedupeKey(command.requestId)

        // 2. 멱등 마커를 선점해 같은 요청의 동시 처리를 먼저 걸러낸다.
        val acquired = deduplicationPort.acquire(dedupeKey, policy.dedupeTtl)

        // 3. 마커가 이미 있으면 접수된 알림을 찾아 같은 결과로 응답한다.
        // 알림이 없으면 앞선 접수가 저장하기 전에 멈췄거나 아직 저장하는 중이므로 신규 요청으로 이어 간다.
        if (!acquired) {
            notificationPersistencePort.findByRequestId(command.requestId)
                ?.let { return it.toResult(duplicated = true) }
        }

        try {
            val now = Instant.now(clock)

            // 4. 신규 요청은 REQUESTED 상태로 접수한다.
            val notification = Notification.request(
                requestId = command.requestId,
                requester = command.requester,
                channel = command.channel,
                recipientId = command.recipientId,
                message = command.message,
                origin = command.origin,
                now = now,
            )

            // 5. worker에 넘길 dispatch 메시지를 outbox payload로 고정한다.
            val dispatchPayload = eventSerializer.serializeDispatch(NotificationDispatchMessage.from(notification))
            val outbox = NotificationOutbox.create(
                notificationId = notification.id,
                topic = policy.dispatchTopic,
                partitionKey = command.recipientId,
                eventPayload = dispatchPayload,
                now = now,
            )

            // 6. 알림 접수와 dispatch 발행 대기열은 같은 DB transaction 경계에서 확정한다.
            // Redis dedupe는 MongoDB rollback 대상이 아니므로, 이 접수가 잡은 마커는 저장 실패 시 catch 블록에서 별도로 해제한다.
            val savedNotification = requestPersistencePort.saveRequested(notification, outbox)

            // 7. 같은 요청이 먼저 저장됐으면 그 알림으로 응답한다.
            if (savedNotification == null) {
                return findStored(command.requestId).toResult(duplicated = true)
            }

            // 8. 인입 채널과 무관하게 동일한 접수 결과를 반환한다.
            return savedNotification.toResult(duplicated = false)
        } catch (e: Exception) {
            // 9. 접수 저장에 실패했다면 이 접수가 잡은 멱등 마커를 해제해 재시도를 허용한다.
            if (acquired) {
                deduplicationPort.release(dedupeKey)
            }
            throw e
        }
    }

    private suspend fun findStored(requestId: String): Notification {
        return notificationPersistencePort.findByRequestId(requestId)
            ?: throw NotificationRequestInProgressException(requestId)
    }

    private fun Notification.toResult(duplicated: Boolean): RequestNotificationResult {
        return RequestNotificationResult(
            notificationId = id,
            status = status,
            duplicated = duplicated,
            acceptedAt = requestedAt,
        )
    }

    private fun requestDedupeKey(requestId: String): String {
        return "notification:request:$requestId"
    }
}
