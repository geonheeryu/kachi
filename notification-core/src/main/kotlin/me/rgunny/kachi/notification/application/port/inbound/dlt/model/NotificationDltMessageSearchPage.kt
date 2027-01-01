package me.rgunny.kachi.notification.application.port.inbound.dlt.model

import me.rgunny.kachi.notification.application.port.outbound.dlt.model.NotificationDltMessageSearchCursor

/**
 * 찾은 발송 DLT의 메시지 한 페이지.
 *
 * @property next 다음 페이지를 읽을 위치(마지막 페이지면 null).
 */
data class NotificationDltMessageSearchPage(
    val messages: List<NotificationDltMessageSummary>,
    val next: NotificationDltMessageSearchCursor?,
)
