package me.rgunny.kachi.notification.application.port.outbound.notification.model

import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationOutbox

/**
 * 한 상태에 오래 머문 알림과 그 재발행 판단의 재료.
 */
data class StalledNotification(
    val notification: Notification,
    /**
     * 마지막 `DEAD -> REQUESTED` 뒤에 `REQUESTED`로 돌아간 횟수.
     */
    val republishCount: Int,
    /**
     * 발행이 끝나지 않은 outbox(없으면 null).
     */
    val unpublishedOutbox: NotificationOutbox?,
)
