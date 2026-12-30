package me.rgunny.kachi.notification.routing.application.port.inbound.problem

import me.rgunny.kachi.notification.routing.application.port.inbound.problem.model.RouteQuarantineCommand
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.RouteNotificationResult

/**
 * story 격리 이벤트를 관리자 x 채널로 라우팅하는 유스케이스.
 *
 * 책임:
 * - eventKey(`qrt:{quarantineId}`) 기준으로 한 번만 라우팅한다 (RoutingJob)
 * - 관리자마다 ACTIVE 바인딩 채널에 결정적 requestId로 알림 요청을 발행한다
 * - 중단됐던 job은 관리자 전체에게 다시 발행하고, 접수 쪽 requestId 멱등이 중복을 거른다
 */
interface RouteQuarantineNotificationUseCase {

    suspend fun routeQuarantine(command: RouteQuarantineCommand): RouteNotificationResult
}
