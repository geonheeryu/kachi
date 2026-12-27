package me.rgunny.kachi.notification.application.port.inbound.backlog.model

import java.time.Instant

/** 한 상태에 머문 알림의 수와 가장 이른 전이 시각. */
data class NotificationStatusBacklog(
    val count: Long,
    /**
     * 알림마다의 마지막 전이 시각 가운데 가장 이른 것(그런 알림이 없으면 null).
     *
     * 재발행하면 `REQUESTED` 알림의 전이 시각도 바뀐다.
     */
    val oldestSince: Instant?,
)
