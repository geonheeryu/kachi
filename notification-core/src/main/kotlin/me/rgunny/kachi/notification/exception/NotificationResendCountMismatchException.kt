package me.rgunny.kachi.notification.exception

import me.rgunny.kachi.notification.domain.NotificationId

/**
 * 운영자가 본 재발송 횟수가 저장된 횟수와 다를 때의 예외.
 *
 * @property currentResendCount 저장된 횟수.
 */
class NotificationResendCountMismatchException(
    val notificationId: NotificationId,
    val currentResendCount: Int,
) : NotificationException(
    errorCode = NotificationErrorCode.RESEND_COUNT_MISMATCH,
    message = "notification resend count mismatch. " +
        "notificationId=${notificationId.id} currentResendCount=$currentResendCount",
)
