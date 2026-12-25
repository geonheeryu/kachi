package me.rgunny.kachi.notification.application.port.outbound.notification.model

import java.time.Instant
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
    /**
     * 마지막으로 발행을 마친 시각(발행한 적이 없으면 null).
     */
    val lastPublishedAt: Instant?,
) {
    /**
     * 재발행 간격을 세기 시작하는 시각.
     *
     * 발행을 기다리는 동안에는 상태가 바뀌지 않아, 상태에 들어온 시각만으로는 방금 나간 메시지를 사라진 것으로 본다.
     */
    val stalledSince: Instant
        get() = maxOf(notification.lastTransitionAt, lastPublishedAt ?: notification.lastTransitionAt)
}
