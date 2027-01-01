package me.rgunny.kachi.notification.application.port.inbound.resend.model

import me.rgunny.kachi.notification.domain.NotificationId

/**
 * 고른 알림 하나를 다시 보낸 결과.
 *
 * @property originalId 고른 알림의 식별자.
 */
sealed interface ResendOutcome {
    val originalId: NotificationId
}
