package me.rgunny.kachi.notification.application.port.inbound.resend.model

/**
 * 여러 건 재발송의 결과.
 *
 * @property outcomes 고른 순서대로 알림마다 하나인 결과.
 */
data class ResendNotificationsResult(
    val outcomes: List<ResendOutcome>,
)
