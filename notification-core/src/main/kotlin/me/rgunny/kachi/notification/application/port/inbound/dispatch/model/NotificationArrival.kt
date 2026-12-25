package me.rgunny.kachi.notification.application.port.inbound.dispatch.model

import java.time.Instant

/** 외부 채널이 받아들인 알림의 수집, 접수, 도착 시각. */
data class NotificationArrival(
    val requestedAt: Instant,
    /** 요약에 쓰인 기사 가운데 가장 이른 수집 시각(요약에서 나오지 않은 알림이면 null). */
    val earliestCollectedAt: Instant?,
    /** 외부 채널의 성공 응답을 받은 시각. */
    val arrivedAt: Instant,
)
