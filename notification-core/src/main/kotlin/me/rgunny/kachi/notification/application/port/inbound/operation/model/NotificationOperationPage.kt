package me.rgunny.kachi.notification.application.port.inbound.operation.model

import me.rgunny.kachi.notification.application.port.outbound.operation.model.NotificationOperationCursor

/**
 * 조작 기록의 한 페이지.
 *
 * @property next 다음 페이지를 읽을 위치(마지막 페이지면 null).
 */
data class NotificationOperationPage(
    val operations: List<NotificationOperationSummary>,
    val next: NotificationOperationCursor?,
)
