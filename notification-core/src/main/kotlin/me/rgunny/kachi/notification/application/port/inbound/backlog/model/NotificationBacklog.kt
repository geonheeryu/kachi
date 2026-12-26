package me.rgunny.kachi.notification.application.port.inbound.backlog.model

import java.time.Instant
import me.rgunny.kachi.notification.domain.NotificationStatus

/** 한 시점에 측정한 알림의 밀림. */
data class NotificationBacklog(
    val measuredAt: Instant,
    /** 발송이 끝나지 않은 상태마다의 밀림(알림이 없는 상태도 포함). */
    val inProgress: Map<NotificationStatus, NotificationStatusBacklog>,
    /** 운영자의 처리를 기다리는 `DEAD` 알림의 수(다시 보낸 알림 제외). */
    val deadCount: Long,
)
