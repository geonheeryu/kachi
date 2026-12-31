package me.rgunny.kachi.notification.routing.application.port.inbound.problem

import me.rgunny.kachi.notification.routing.application.port.inbound.problem.model.RouteExclusionCommand
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.RouteNotificationResult

/**
 * 기사 제외 이벤트를 관리자 x 채널로 라우팅하는 유스케이스.
 */
interface RouteExclusionNotificationUseCase {

    suspend fun routeExclusion(command: RouteExclusionCommand): RouteNotificationResult
}
