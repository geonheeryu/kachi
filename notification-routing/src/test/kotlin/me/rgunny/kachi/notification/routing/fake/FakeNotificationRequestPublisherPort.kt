package me.rgunny.kachi.notification.routing.fake

import me.rgunny.kachi.notification.routing.application.port.outbound.messaging.NotificationRequestPublisherPort
import me.rgunny.kachi.notification.routing.application.port.outbound.messaging.model.NotificationRequest

/**
 * 발행한 요청을 기록하는 publisher([failAt]번째 발행은 실패하며 0부터 셈).
 */
class FakeNotificationRequestPublisherPort : NotificationRequestPublisherPort {
    val published = mutableListOf<NotificationRequest>()
    var failAt: Int? = null
    var onPublish: ((NotificationRequest) -> Unit)? = null

    override suspend fun publish(request: NotificationRequest) {
        if (failAt == published.size) {
            throw IllegalStateException("publish failed. requestId=${request.requestId}")
        }
        published += request
        onPublish?.invoke(request)
    }
}
