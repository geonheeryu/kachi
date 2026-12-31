package me.rgunny.kachi.notification.routing.application.port.inbound.routing

import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.RouteNotificationResult
import me.rgunny.kachi.notification.routing.application.port.inbound.routing.model.RouteSummaryCommand

/**
 * story 요약 버전을 그 story의 키워드를 구독한 수신자 x 채널로 라우팅하는 유스케이스.
 */
interface RouteSummaryNotificationUseCase {

    suspend fun routeSummary(command: RouteSummaryCommand): RouteNotificationResult
}
