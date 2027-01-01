package me.rgunny.kachi.notification.application.port.inbound.dlt.model

import me.rgunny.kachi.notification.application.port.outbound.dlt.model.NotificationDltMessageSearchCursor
import me.rgunny.kachi.notification.application.port.outbound.dlt.model.NotificationDltMessageSearchFilter

/**
 * 발송 DLT의 메시지 검색의 조회 조건.
 *
 * @property after 앞 페이지의 [NotificationDltMessageSearchPage.next](첫 페이지면 null).
 */
data class NotificationDltMessageSearchQuery(
    val filter: NotificationDltMessageSearchFilter,
    val after: NotificationDltMessageSearchCursor?,
    val size: Int,
) {

    init {
        require(size in 1..MAX_SIZE) { "size must be between 1 and $MAX_SIZE" }
    }

    private companion object {
        const val MAX_SIZE = 100
    }
}
