package me.rgunny.kachi.notification.domain

/**
 * 재발송으로 바뀐 원래 알림과 새로 만든 알림.
 */
data class ResentNotification(
    val original: Notification,
    val created: Notification,
)
