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
     * 조회한 뒤 상태나 outbox가 바뀌어 저장하지 않은 알림 수.
     */
    val conflicted: Int,
    /**
     * 처리하다 예외가 난 알림 수.
     */
    val failed: Int,
    /**
     * 이 주기의 기준 시각.
     */
    val tickedAt: Instant,
)
