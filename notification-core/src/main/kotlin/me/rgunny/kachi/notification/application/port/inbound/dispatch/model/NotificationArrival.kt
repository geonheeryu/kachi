package me.rgunny.kachi.notification.application.port.inbound.dispatch.model

import java.time.Instant

/** 외부 채널이 받아들인 알림의 수집, 접수, 도착 시각. */
data class NotificationArrival(
    val requestedAt: Instant,
    val earliestCollectedAt: Instant?,
    /** 외부 채널의 성공 응답을 받은 시각. */
    val arrivedAt: Instant,
)
