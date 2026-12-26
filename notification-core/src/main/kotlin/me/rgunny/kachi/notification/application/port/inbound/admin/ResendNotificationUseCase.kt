package me.rgunny.kachi.notification.application.port.inbound.admin

import me.rgunny.kachi.notification.application.port.inbound.admin.model.ResendNotificationCommand
import me.rgunny.kachi.notification.application.port.inbound.admin.model.ResendNotificationResult

/**
 * 운영자가 알림을 다시 보내는 유스케이스.
 */
interface ResendNotificationUseCase {

    /**
     * 원래 알림과 같은 내용의 새 알림을 접수하는 함수.
     *
     * 원래 알림이 없으면 `NotificationNotFoundException`을, 저장된 횟수가 운영자가 본 횟수와 다르면 `NotificationResendCountMismatchException`을 던진다.
     * 저장하다 난 예외를 던졌으면 접수됐는지 알 수 없다.
     */
    suspend fun resend(command: ResendNotificationCommand): ResendNotificationResult
}
