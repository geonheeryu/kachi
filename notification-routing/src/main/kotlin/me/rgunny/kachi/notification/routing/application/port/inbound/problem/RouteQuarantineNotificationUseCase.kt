package me.rgunny.kachi.notification.routing.application.port.inbound.problem

import me.rgunny.kachi.notification.routing.application.port.inbound.problem.model.RouteQuarantineCommand
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.RouteNotificationResult

/**
 * story 격리 이벤트를 관리자 x 채널로 라우팅하는 유스케이스.
 */
interface RouteQuarantineNotificationUseCase {

    suspend fun routeQuarantine(command: RouteQuarantineCommand): RouteNotificationResult
}
