package me.rgunny.kachi.notification.fake

import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationRequestPersistencePort
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationOutbox

/** 같은 requestId가 이미 있으면 저장하지 않는 알림 접수 저장 포트. */
class FakeNotificationRequestPersistencePort(
    private val notificationPersistencePort: FakeNotificationPersistencePort,
    private val outboxPersistencePort: FakeOutboxPersistencePort,
) : NotificationRequestPersistencePort {
    var saveFailure: RuntimeException? = null

    /** 저장하기 직전에 다른 접수가 먼저 저장한 알림. */
    var savedByOther: Notification? = null

    override suspend fun saveRequested(
        notification: Notification,
        outbox: NotificationOutbox,
    ): Notification? {
        saveFailure?.let { throw it }
        savedByOther?.let { notificationPersistencePort.put(it) }
        if (notificationPersistencePort.findByRequestId(notification.requestId) != null) {
            return null
        }

        val savedNotification = notificationPersistencePort.save(notification)
        outboxPersistencePort.save(outbox)
        return savedNotification
    }
}
