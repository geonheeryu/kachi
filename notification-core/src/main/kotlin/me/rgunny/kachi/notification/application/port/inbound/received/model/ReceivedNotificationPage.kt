package me.rgunny.kachi.notification.application.port.inbound.received.model

import me.rgunny.kachi.notification.application.port.outbound.notification.model.ReceivedNotificationCursor

/**
 * 받은 알림의 한 페이지.
 *
 * @property next 다음 페이지를 읽을 위치(마지막 페이지면 null).
 */
data class ReceivedNotificationPage(
    val notifications: List<ReceivedNotification>,
    val next: ReceivedNotificationCursor?
)
