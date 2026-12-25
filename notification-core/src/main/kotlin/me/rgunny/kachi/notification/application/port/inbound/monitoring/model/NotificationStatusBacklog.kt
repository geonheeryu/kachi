package me.rgunny.kachi.notification.application.port.inbound.monitoring.model

import java.time.Instant

/** 한 상태에 머문 알림의 수와 그 상태에 가장 먼저 들어온 시각. */
data class NotificationStatusBacklog(
    val count: Long,
    /** 가장 오래 머문 알림이 이 상태가 된 시각(그런 알림이 없으면 null). */
    val oldestSince: Instant?,
)
