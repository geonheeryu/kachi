package me.rgunny.kachi.notification.service.fake

import me.rgunny.kachi.notification.application.port.inbound.monitoring.MeasureNotificationBacklogUseCase
import me.rgunny.kachi.notification.application.port.inbound.monitoring.model.NotificationBacklog
import me.rgunny.kachi.notification.service.fixture.NotificationServiceTestFixture

/** 정해 둔 밀림을 돌려주거나 정해 둔 예외를 던지는 측정 유스케이스. */
class StubMeasureNotificationBacklogUseCase : MeasureNotificationBacklogUseCase {

    var backlog: NotificationBacklog = NotificationServiceTestFixture.notificationBacklog()
    var failure: Exception? = null

    override suspend fun measure(): NotificationBacklog {
        failure?.let { throw it }

        return backlog
    }
}
