package me.rgunny.kachi.notification.application.port.inbound.monitoring

import me.rgunny.kachi.notification.application.port.inbound.monitoring.model.NotificationBacklog

/** 발송이 끝나지 않은 알림과 복구를 기다리는 알림의 양을 측정하는 유스케이스. */
interface MeasureNotificationBacklogUseCase {

    suspend fun measure(): NotificationBacklog
}
