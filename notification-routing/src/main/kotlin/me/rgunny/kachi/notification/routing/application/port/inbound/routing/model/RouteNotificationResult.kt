package me.rgunny.kachi.notification.routing.application.port.inbound.routing.model

import me.rgunny.kachi.notification.routing.domain.RoutingJobId

/**
 * 이번 호출이 아니라 job에 기록된 최종값으로 센 라우팅 결과.
 */
data class RouteNotificationResult(
    val jobId: RoutingJobId,
    val outcome: RouteNotificationOutcome,
    val targetCount: Int,
    val publishedCount: Int,
)
