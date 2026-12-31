package me.rgunny.kachi.notification.routing.application.port.outbound.messaging

import me.rgunny.kachi.notification.routing.application.port.outbound.messaging.model.NotificationRequest

/**
 * 알림 요청 1건을 접수 topic으로 발행하는 출력 포트.
 *
 * 구현은 broker의 ack를 받은 뒤에 돌아와야 한다(먼저 돌아오면 발행하지 못한 요청도 끝난 것으로 저장되어 알림이 유실됨).
 */
interface NotificationRequestPublisherPort {

    suspend fun publish(request: NotificationRequest)
}
