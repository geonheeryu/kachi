package me.rgunny.kachi.notification.application.port.inbound.admin.model

import me.rgunny.kachi.notification.domain.NotificationId

/**
 * 새 알림으로 접수한 결과.
 *
 * @property notificationId 새로 만든 알림의 식별자.
 * @property resendCount 이번을 포함해 고른 알림을 다시 보낸 횟수.
 */
data class ResendAccepted(
    override val originalId: NotificationId,
    val notificationId: NotificationId,
    val resendCount: Int,
) : ResendOutcome
