package me.rgunny.kachi.notification.application.port.inbound.received.model

import me.rgunny.kachi.notification.application.port.outbound.notification.model.ReceivedNotificationCursor

/**
 * 받은 알림의 조회 조건.
 *
 * @property after 앞 페이지의 [ReceivedNotificationPage.next](첫 페이지면 null).
 */
data class ReceivedNotificationQuery(
    val recipientId: String,
    val after: ReceivedNotificationCursor?,
    val size: Int
) {

    init {
        require(recipientId.isNotBlank()) { "recipientId must not be blank" }
        require(size in 1..MAX_SIZE) { "size must be between 1 and $MAX_SIZE" }
    }

    private companion object {
        const val MAX_SIZE = 100
    }
}
