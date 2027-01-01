package me.rgunny.kachi.notification.application.service.resend

import java.time.Duration

/**
 * 여러 건 재발송의 속도.
 *
 * @property publishInterval 수신자와 채널이 같은 알림의 발행 시각을 띄우는 간격.
 */
data class ResendNotificationsPolicy(
    val publishInterval: Duration,
) {
    init {
        require(publishInterval.isPositive) { "publishInterval must be positive" }
    }
}
