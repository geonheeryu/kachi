package me.rgunny.kachi.notification.application.service

/**
 * 멈춘 알림 하나를 처리한 결과.
 */
internal enum class RepublishOutcome(
    /**
     * 저장된 상태를 바꿨는지 여부.
     */
    val changed: Boolean,
) {
    REPUBLISHED(changed = true),
    EXPIRED(changed = true),
    WAITING(changed = false),
    CONFLICTED(changed = false),
    FAILED(changed = false),
}
