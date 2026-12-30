package me.rgunny.kachi.notification.application.port.inbound.operation.model

import me.rgunny.kachi.notification.application.port.outbound.operation.model.NotificationOperationCursor
import me.rgunny.kachi.notification.application.port.outbound.operation.model.NotificationOperationFilter

/**
 * 조작 기록의 조회 조건.
 *
 * @property after 앞 페이지의 [NotificationOperationPage.next](첫 페이지면 null).
 */
data class NotificationOperationQuery(
    val filter: NotificationOperationFilter,
    val after: NotificationOperationCursor?,
    val size: Int,
) {

    init {
        require(size in 1..MAX_SIZE) { "size must be between 1 and $MAX_SIZE" }
    }

    private companion object {
        const val MAX_SIZE = 100
    }
}
