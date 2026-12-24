package me.rgunny.kachi.notification.application.port.inbound.dispatch

import me.rgunny.kachi.notification.application.port.inbound.dispatch.model.RepublishStalledNotificationResult

/**
 * 멈춘 알림을 다시 발행하거나 끝내는 유스케이스.
 */
interface RepublishStalledNotificationUseCase {

    /**
     * 한 주기의 멈춘 알림을 처리하는 함수.
     *
     * 알림 하나의 실패는 예외로 나오지 않고 결과의 건수로만 남는다.
     */
    suspend fun republishStalled(): RepublishStalledNotificationResult
}
