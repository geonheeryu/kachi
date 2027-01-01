package me.rgunny.kachi.notification.application.port.inbound.admin.model

import java.time.Duration
import me.rgunny.kachi.notification.domain.NotificationId

/**
 * 운영자의 재발송 요청.
 *
 * @property seenResendCount 운영자가 화면에서 본, 원래 알림을 다시 보낸 횟수.
 * @property publishDelay 접수한 뒤 새 알림을 발행하기까지 미루는 시간.
 */
data class ResendNotificationCommand(
    val notificationId: NotificationId,
    val seenResendCount: Int,
    val reason: String,
    val publishDelay: Duration = Duration.ZERO,
)
