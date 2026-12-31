package me.rgunny.kachi.notification.application.port.inbound.outbox.model

import me.rgunny.kachi.notification.application.port.outbound.outbox.model.NotificationOutboxSearchCursor
import me.rgunny.kachi.notification.application.port.outbound.outbox.model.NotificationOutboxSearchFilter

/**
 * 알림 outbox 검색의 조회 조건.
 *
 * @property after 앞 페이지의 [NotificationOutboxSearchPage.next](첫 페이지면 null).
 */
data class NotificationOutboxSearchQuery(
    val filter: NotificationOutboxSearchFilter,
    val after: NotificationOutboxSearchCursor?,
    val size: Int,
) {

    init {
        require(size in 1..MAX_SIZE) { "size must be between 1 and $MAX_SIZE" }
    }

    private companion object {
        const val MAX_SIZE = 100
    }
}
