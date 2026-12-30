package me.rgunny.kachi.notification.fake

import me.rgunny.kachi.notification.application.port.outbound.dlt.NotificationDltMessageAdminPersistencePort
import me.rgunny.kachi.notification.domain.NotificationDltMessage
import me.rgunny.kachi.notification.domain.NotificationDltMessageId
import me.rgunny.kachi.notification.domain.NotificationDltMessageStatus
import me.rgunny.kachi.notification.domain.NotificationOperation

class FakeNotificationDltMessageAdminPersistencePort(
    private val messages: List<NotificationDltMessage> = emptyList(),
) : NotificationDltMessageAdminPersistencePort {
    val operations = mutableListOf<NotificationOperation>()
    var forceDiscardMismatch: Boolean = false
    var lastStatus: NotificationDltMessageStatus? = null
        private set
    var lastBatchSize: Int? = null
        private set

    override suspend fun findByStatus(
        status: NotificationDltMessageStatus,
        batchSize: Int,
    ): List<NotificationDltMessage> {
        lastStatus = status
        lastBatchSize = batchSize
        return messages
            .filter { it.status == status }
            .sortedByDescending { it.deadLetteredAt }
            .take(batchSize)
    }

    override suspend fun findById(messageId: NotificationDltMessageId): NotificationDltMessage? {
        return messages.firstOrNull { it.id == messageId }
    }

    override suspend fun discardIfPending(message: NotificationDltMessage): NotificationDltMessage? {
        if (forceDiscardMismatch || message.status != NotificationDltMessageStatus.DISCARDED) {
            return null
        }
        return message
    }

    override suspend fun discardIfPending(
        message: NotificationDltMessage,
        operation: NotificationOperation,
    ): NotificationDltMessage? {
        return discardIfPending(message)?.also { operations += operation }
    }
}
