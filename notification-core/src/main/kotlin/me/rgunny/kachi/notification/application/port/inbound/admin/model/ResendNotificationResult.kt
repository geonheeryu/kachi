package me.rgunny.kachi.notification.application.port.inbound.admin.model

import me.rgunny.kachi.notification.domain.NotificationId
import java.time.Instant

/**
 * 운영자 재발송의 접수 결과.
 *
 * @property notificationId 새로 만든 알림의 식별자.
 * @property originalId 다시 보낸 원래 알림의 식별자.
 * @property resendCount 이번을 포함해 원래 알림을 다시 보낸 횟수.
 */
data class ResendNotificationResult(
    val notificationId: NotificationId,
    val originalId: NotificationId,
    val resendCount: Int,
    val requestedAt: Instant,
)
