package me.rgunny.kachi.notification.fake

import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationResendPersistencePort
import me.rgunny.kachi.notification.domain.NotificationOperation
import me.rgunny.kachi.notification.domain.NotificationOutbox
import me.rgunny.kachi.notification.domain.ResentNotification

/**
 * [notificationPersistencePort]에 저장된 횟수를 비교하는 메모리 재발송 저장소.
 */
class FakeNotificationResendPersistencePort(
    private val notificationPersistencePort: FakeNotificationPersistencePort,
) : NotificationResendPersistencePort {
    val outboxes = mutableListOf<NotificationOutbox>()
    val operations = mutableListOf<NotificationOperation>()

    /** 저장 직전에 끼어드는 다른 재발송. */
    var beforeSave: suspend () -> Unit = {}

    override suspend fun saveResent(resent: ResentNotification, outbox: NotificationOutbox): Boolean {
        beforeSave()
        val stored = notificationPersistencePort.findById(resent.original.id)
        if (stored?.resendCount != resent.original.resendCount - 1) {
            return false
        }
        notificationPersistencePort.put(resent.original)
        notificationPersistencePort.put(resent.created)
        outboxes += outbox
        return true
    }

    override suspend fun saveResent(
        resent: ResentNotification,
        outbox: NotificationOutbox,
        operation: NotificationOperation,
    ): Boolean {
        return saveResent(resent, outbox).also { saved -> if (saved) operations += operation }
    }
}
