package me.rgunny.kachi.notification.routing.domain

/**
 * routing job의 진행 상태(라우팅 도중 중단된 job도 STARTED).
 */
enum class RoutingJobStatus {
    STARTED,
    COMPLETED,
}
