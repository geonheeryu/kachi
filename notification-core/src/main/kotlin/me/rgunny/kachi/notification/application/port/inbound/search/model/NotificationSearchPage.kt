package me.rgunny.kachi.notification.application.port.inbound.search.model

import me.rgunny.kachi.notification.application.port.inbound.admin.model.NotificationSummary
import me.rgunny.kachi.notification.application.port.outbound.notification.model.NotificationSearchCursor

/**
 * 찾은 알림의 한 페이지.
 *
 * @property next 다음 페이지를 읽을 위치(마지막 페이지면 null).
 */
data class NotificationSearchPage(
    val notifications: List<NotificationSummary>,
    val next: NotificationSearchCursor?,
)
