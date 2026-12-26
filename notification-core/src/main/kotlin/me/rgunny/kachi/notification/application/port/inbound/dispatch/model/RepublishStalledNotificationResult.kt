package me.rgunny.kachi.notification.application.port.inbound.dispatch.model

import java.time.Instant

/**
 * 멈춘 알림을 처리한 한 주기의 결과.
 */
data class RepublishStalledNotificationResult(
    /**
     * 다시 발행하도록 저장한 알림 수.
     */
    val republished: Int,
    /**
     * 기한을 넘겨 `DEAD`로 끝낸 알림 수.
     */
    val expired: Int,
    /**
     * 재발행 간격이나 outbox의 발행을 기다려 그대로 둔 알림 수.
     */
    val waiting: Int,
    /**
     * 조회한 뒤 상태나 outbox가 바뀌어 저장하지 않은 알림 수.
     */
    val conflicted: Int,
    /**
     * 처리하다 예외가 난 알림 수.
     */
    val failed: Int,
    /**
     * 조회 상한에 닿아 멈췄는지 여부.
     *
     * 이어지면 기다리거나 실패하는 알림이 상한만큼 앞을 채워 뒤의 알림이 처리되지 않는다.
     */
    val scanLimitReached: Boolean,
    /**
     * 이 주기가 시작한 시각.
     */
    val tickedAt: Instant,
)
