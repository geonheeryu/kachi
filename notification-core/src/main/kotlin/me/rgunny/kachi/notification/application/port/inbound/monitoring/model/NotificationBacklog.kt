package me.rgunny.kachi.notification.application.port.inbound.monitoring.model

import java.time.Instant
import me.rgunny.kachi.notification.domain.NotificationStatus

/** 한 시점에 측정한 알림의 밀림. */
data class NotificationBacklog(
    val measuredAt: Instant,
    /** 발송이 끝나지 않은 상태마다의 밀림. 알림이 없는 상태도 든다. */
    val inProgress: Map<NotificationStatus, NotificationStatusBacklog>,
    /** 운영자의 복구를 기다리는 `DEAD` 알림의 수. */
    val deadCount: Long,
)
