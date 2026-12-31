package me.rgunny.kachi.notification.fake

import java.time.Instant
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationRepublishPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.notification.model.StalledNotification
import me.rgunny.kachi.notification.application.port.outbound.notification.model.StalledNotificationCursor
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.NotificationOperation
import me.rgunny.kachi.notification.domain.NotificationOutbox

/**
 * 멈춘 알림을 메모리에 두는 재발행 저장 포트.
 */
class FakeNotificationRepublishPersistencePort(
    stalled: List<StalledNotification>,
) : NotificationRepublishPersistencePort {

    val requested = mutableListOf<Notification>()
    val outboxes = mutableListOf<NotificationOutbox>()
    val expired = mutableListOf<Notification>()
    val operations = mutableListOf<NotificationOperation>()
    val limits = mutableListOf<Int>()

    /** 조회한 뒤 다른 처리가 먼저 바꾼 알림. */
    val conflicting = mutableSetOf<NotificationId>()

    /** 저장할 때 던질 예외. */
    val failing = mutableMapOf<NotificationId, Exception>()

    private val ordered = stalled.sortedWith(
        compareBy({ it.notification.lastTransitionAt }, { it.notification.id.id }),
    )

    override suspend fun findStalled(
        enteredBefore: Instant,
        after: StalledNotificationCursor?,
        limit: Int,
    ): List<StalledNotification> {
        limits += limit
        return ordered
            .filter { it.notification.lastTransitionAt < enteredBefore }
            .dropWhile { after != null && StalledNotificationCursor.after(it.notification) != after }
            .drop(if (after == null) 0 else 1)
            .take(limit)
    }

    override suspend fun saveRequested(
        notification: Notification,
        previous: Notification,
        outbox: NotificationOutbox,
    ): Boolean {
        if (!matches(notification, previous)) {
            return false
        }
        requested += notification
        outboxes += outbox
        return true
    }

    override suspend fun saveRequested(
        notification: Notification,
        previous: Notification,
        outbox: NotificationOutbox,
        operation: NotificationOperation,
    ): Boolean {
        return saveRequested(notification, previous, outbox).also { saved -> if (saved) operations += operation }
    }

    override suspend fun saveExpired(notification: Notification, previous: Notification): Boolean {
        if (!matches(notification, previous)) {
            return false
        }
        expired += notification
        return true
    }

    private fun matches(notification: Notification, previous: Notification): Boolean {
        failing[notification.id]?.let { throw it }
        return notification.id !in conflicting && ordered.any { it.notification === previous }
    }
}
