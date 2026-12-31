package me.rgunny.kachi.notification.domain

import java.time.Instant
import java.util.UUID

/**
 * 관리자가 알림에 한 조작 하나의 기록.
 *
 * @property targetId 종류마다 다른 대상의 식별자. 재발송은 원래 알림, outbox 복구는 outbox, DLT 폐기는 DLT 메시지다.
 * @property adminId 조작한 관리자의 식별자. access token의 `sub`와 같은 값이다.
 * @property reason 관리자가 적은 사유.
 * @property fromStatus 조작 전 대상의 상태 이름.
 * @property toStatus 조작 후 대상의 상태 이름. 재발송은 원래 알림의 상태를 바꾸지 않아 [fromStatus]와 같다.
 * @property createdNotificationId 재발송으로 새로 만든 알림(재발송이 아니면 null).
 */
class NotificationOperation private constructor(
    val id: NotificationOperationId,
    val type: NotificationOperationType,
    val targetId: UUID,
    val adminId: UUID,
    val reason: String,
    val fromStatus: String,
    val toStatus: String,
    val createdNotificationId: NotificationId?,
    val operatedAt: Instant,
) {
    init {
        require(reason.isNotBlank()) { "reason must not be blank" }
        require((type == NotificationOperationType.RESEND) == (createdNotificationId != null)) {
            "createdNotificationId is required only for RESEND, type=$type"
        }
    }

    companion object {

        /** 재발송의 기록을 만드는 함수. */
        fun resend(resent: ResentNotification, adminId: UUID): NotificationOperation {
            val resend = requireNotNull(resent.created.resend) { "created notification must have resend information" }

            return NotificationOperation(
                id = NotificationOperationId.newId(),
                type = NotificationOperationType.RESEND,
                targetId = resent.original.id.id,
                adminId = adminId,
                reason = resend.reason,
                fromStatus = resent.original.status.name,
                toStatus = resent.original.status.name,
                createdNotificationId = resent.created.id,
                operatedAt = resent.created.requestedAt,
            )
        }

        /** outbox 복구의 기록을 만드는 함수. */
        fun recoverOutbox(
            previous: NotificationOutbox,
            recovered: NotificationOutbox,
            adminId: UUID,
            reason: String,
            now: Instant,
        ): NotificationOperation {
            require(previous.id == recovered.id) { "previous and recovered must be the same outbox" }

            return NotificationOperation(
                id = NotificationOperationId.newId(),
                type = NotificationOperationType.OUTBOX_RECOVERY,
                targetId = recovered.id.id,
                adminId = adminId,
                reason = reason,
                fromStatus = previous.outboxStatus.name,
                toStatus = recovered.outboxStatus.name,
                createdNotificationId = null,
                operatedAt = now,
            )
        }

        /** DLT 폐기의 기록을 만드는 함수. */
        fun discardDltMessage(
            previous: NotificationDltMessage,
            discarded: NotificationDltMessage,
            adminId: UUID,
        ): NotificationOperation {
            require(previous.id == discarded.id) { "previous and discarded must be the same dlt message" }

            return NotificationOperation(
                id = NotificationOperationId.newId(),
                type = NotificationOperationType.DLT_DISCARD,
                targetId = discarded.id.id,
                adminId = adminId,
                reason = requireNotNull(discarded.discardReason) { "discarded message must have discardReason" },
                fromStatus = previous.status.name,
                toStatus = discarded.status.name,
                createdNotificationId = null,
                operatedAt = requireNotNull(discarded.discardedAt) { "discarded message must have discardedAt" },
            )
        }

        /** 저장된 기록을 복원하는 함수. */
        fun restore(
            id: NotificationOperationId,
            type: NotificationOperationType,
            targetId: UUID,
            adminId: UUID,
            reason: String,
            fromStatus: String,
            toStatus: String,
            createdNotificationId: NotificationId?,
            operatedAt: Instant,
        ): NotificationOperation {
            return NotificationOperation(
                id = id,
                type = type,
                targetId = targetId,
                adminId = adminId,
                reason = reason,
                fromStatus = fromStatus,
                toStatus = toStatus,
                createdNotificationId = createdNotificationId,
                operatedAt = operatedAt,
            )
        }
    }
}
