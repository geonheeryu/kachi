package me.rgunny.kachi.notification.application.port.inbound.resend.model

/**
 * 관리자가 고른 알림 여러 건을 한 사유로 다시 보내는 요청.
 *
 * @property targets 접수할 순서대로 고른 알림.
 */
data class ResendNotificationsCommand(
    val targets: List<ResendTarget>,
    val reason: String,
) {

    init {
        require(targets.size in 1..MAX_TARGETS) { "targets must be between 1 and $MAX_TARGETS" }
        require(targets.distinctBy { it.notificationId }.size == targets.size) { "targets must not be duplicated" }
        require(reason.isNotBlank()) { "reason must not be blank" }
    }

    private companion object {
        const val MAX_TARGETS = 100
    }
}
