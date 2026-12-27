package me.rgunny.kachi.notification.service.fake

import me.rgunny.kachi.notification.application.port.inbound.outbox.MeasureNotificationOutboxBacklogUseCase
import me.rgunny.kachi.notification.application.port.inbound.outbox.model.NotificationOutboxBacklog
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture

/** 정해 둔 측정값을 돌려주거나 정해 둔 예외를 던지는 측정 유스케이스. */
class StubMeasureNotificationOutboxBacklogUseCase : MeasureNotificationOutboxBacklogUseCase {

    var backlog: NotificationOutboxBacklog = NotificationServiceTestFixture.outboxBacklog()
    var failure: Exception? = null

    override suspend fun measure(): NotificationOutboxBacklog {
        failure?.let { throw it }

        return backlog
    }
}
