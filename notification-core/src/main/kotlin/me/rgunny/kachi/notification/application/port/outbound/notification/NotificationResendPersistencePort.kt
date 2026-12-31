package me.rgunny.kachi.notification.application.port.outbound.notification

import me.rgunny.kachi.notification.domain.NotificationOperation
import me.rgunny.kachi.notification.domain.NotificationOutbox
import me.rgunny.kachi.notification.domain.ResentNotification

/**
 * 운영자 재발송을 저장하는 출력 포트.
 */
interface NotificationResendPersistencePort {

    /**
     * 새 알림, 새 알림의 outbox, 원래 알림의 다시 보낸 횟수를 한 트랜잭션에 저장하는 함수.
     *
     * 원래 알림에서는 횟수와 변경 시각만 바꾼다.
     * 저장된 횟수가 재발송 전 횟수와 다르면 아무것도 바꾸지 않고 false를 반환한다.
     * 예외를 던졌으면 저장됐는지 알 수 없다.
     */
    suspend fun saveResent(resent: ResentNotification, outbox: NotificationOutbox): Boolean

    /**
     * 재발송과 그 기록을 한 트랜잭션에 저장하는 함수.
     *
     * 저장된 횟수가 재발송 전 횟수와 다르면 [operation]을 포함해 아무것도 저장하지 않고 false를 반환한다.
     * 예외를 던졌으면 저장됐는지 알 수 없다.
     */
    suspend fun saveResent(
        resent: ResentNotification,
        outbox: NotificationOutbox,
        operation: NotificationOperation,
    ): Boolean
}
