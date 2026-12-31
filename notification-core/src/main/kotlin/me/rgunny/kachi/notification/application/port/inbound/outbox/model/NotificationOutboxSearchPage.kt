package me.rgunny.kachi.notification.application.port.inbound.outbox.model

import me.rgunny.kachi.notification.application.port.outbound.outbox.model.NotificationOutboxSearchCursor

/**
 * 찾은 알림 outbox 한 페이지.
 *
 * @property next 다음 페이지를 읽을 위치(마지막 페이지면 null).
 */
data class NotificationOutboxSearchPage(
    val outboxes: List<NotificationOutboxSummary>,
    val next: NotificationOutboxSearchCursor?,
)
