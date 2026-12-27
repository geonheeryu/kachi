package me.rgunny.kachi.notification.application.port.inbound.outbox.model

import java.time.Instant

/** 한 시점에 측정한 outbox 발행 대기 현황. */
data class NotificationOutboxBacklog(
    val measuredAt: Instant,
    /** 발행이 끝나지 않은 행 가운데 가장 이른 생성 시각(그런 행이 없으면 null). */
    val oldestPendingAt: Instant?,
    /** 재시도가 끝나 복구를 기다리는 행의 수(발송이 끝난 알림의 행 제외). */
    val deadCount: Long,
)
