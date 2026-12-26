package me.rgunny.kachi.notification.domain

/**
 * 운영자가 다시 보내 생긴 알림의 재발송 정보.
 *
 * @property originalId 다시 보낸 원래 알림의 식별자.
 * @property reason 운영자가 적은 사유.
 */
data class NotificationResend(
    val originalId: NotificationId,
    val reason: String,
) {
    init {
        require(reason.isNotBlank()) { "reason must not be blank" }
    }
}
