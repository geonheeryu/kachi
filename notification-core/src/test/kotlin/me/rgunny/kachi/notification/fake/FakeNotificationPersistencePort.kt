package me.rgunny.kachi.notification.fake

import java.time.Instant
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationPersistencePort
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationId
import me.rgunny.kachi.notification.domain.NotificationStatus

class FakeNotificationPersistencePort : NotificationPersistencePort {
    val saved = mutableListOf<Notification>()
    val notificationsByRequestId = mutableMapOf<String, Notification>()
    private val notificationsById = mutableMapOf<NotificationId, Notification>()
    val notifications: List<Notification>
        get() = notificationsById.values.toList()
    var saveFailure: RuntimeException? = null
    var claimRequestedEnabled = true
    var claimRetryWaitEnabled = true

    /** 다음 REQUESTED claim 한 번이 던질 예외. */
    var claimFailure: RuntimeException? = null
    var retryWaitClaimCount = 0

    /** 식별자로 읽을 때 예외를 던질 알림(던지지 않으면 null). */
    var unreadableId: NotificationId? = null

    /** 식별자로 읽은 알림(읽은 순서). */
    val readIds = mutableListOf<NotificationId>()

    fun put(notification: Notification) {
        notificationsById[notification.id] = notification
        notificationsByRequestId[notification.requestId] = notification
    }

    override suspend fun save(notification: Notification): Notification {
        saveFailure?.let { throw it }
        saved += notification
        put(notification)
        return notification
    }

    override suspend fun findById(notificationId: NotificationId): Notification? {
        readIds += notificationId
        if (notificationId == unreadableId) throw IllegalStateException("store unavailable")
        return notificationsById[notificationId]
    }

    override suspend fun findByRequestId(requestId: String): Notification? {
        return notificationsByRequestId[requestId]
    }

    override suspend fun findStaleProcessing(
        threshold: Instant,
        batchSize: Int,
    ): List<Notification> {
        return notificationsById.values
            .filter { it.status == NotificationStatus.PROCESSING && it.claimedAt != null && it.claimedAt!! < threshold }
            .take(batchSize)
    }

    override suspend fun claimFromRequested(
        notificationId: NotificationId,
        workerId: String,
        now: Instant,
    ): Notification? {
        claimFailure?.let {
            claimFailure = null
            throw it
        }
        if (!claimRequestedEnabled) {
            return null
        }
        val notification = notificationsById[notificationId] ?: return null
        if (notification.status != NotificationStatus.REQUESTED) {
            return null
        }
        return notification.markProcessing(now, workerId).also(::put)
    }

    override suspend fun claimFromRetryWait(
        notificationId: NotificationId,
        workerId: String,
        now: Instant,
    ): Notification? {
        retryWaitClaimCount += 1
        if (!claimRetryWaitEnabled) {
            return null
        }
        val notification = notificationsById[notificationId] ?: return null
        if (notification.status != NotificationStatus.RETRY_WAIT) {
            return null
        }
        return notification.markProcessing(now, workerId).also(::put)
    }
}
