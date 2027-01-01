package me.rgunny.kachi.notification.application.port.inbound.search.model

import me.rgunny.kachi.notification.application.port.outbound.notification.model.NotificationSearchCursor
import me.rgunny.kachi.notification.application.port.outbound.notification.model.NotificationSearchFilter

/**
 * 알림 검색의 조회 조건.
 *
 * @property after 앞 페이지의 [NotificationSearchPage.next](첫 페이지면 null).
 */
data class NotificationSearchQuery(
    val filter: NotificationSearchFilter,
    val after: NotificationSearchCursor?,
    val size: Int,
) {

    init {
        require(size in 1..MAX_SIZE) { "size must be between 1 and $MAX_SIZE" }
    }

    private companion object {
        const val MAX_SIZE = 100
    }
}
