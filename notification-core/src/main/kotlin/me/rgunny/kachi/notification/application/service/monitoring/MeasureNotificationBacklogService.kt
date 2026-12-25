package me.rgunny.kachi.notification.application.service.monitoring

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.notification.application.port.inbound.monitoring.MeasureNotificationBacklogUseCase
import me.rgunny.kachi.notification.application.port.inbound.monitoring.model.NotificationBacklog
import me.rgunny.kachi.notification.application.port.inbound.monitoring.model.NotificationStatusBacklog
import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationBacklogPersistencePort
import me.rgunny.kachi.notification.domain.NotificationStatus

/** 상태마다 알림의 수와 가장 오래 머문 시각을 모아 밀림을 측정하는 application service. */
class MeasureNotificationBacklogService(
    private val backlogPersistencePort: NotificationBacklogPersistencePort,
    private val clock: Clock,
) : MeasureNotificationBacklogUseCase {

    override suspend fun measure(): NotificationBacklog {
        return NotificationBacklog(
            measuredAt = Instant.now(clock),
            inProgress = IN_PROGRESS_STATUSES.associateWith { measure(it) },
            deadCount = backlogPersistencePort.countByStatus(NotificationStatus.DEAD),
        )
    }

    private suspend fun measure(status: NotificationStatus): NotificationStatusBacklog {
        return NotificationStatusBacklog(
            count = backlogPersistencePort.countByStatus(status),
            oldestSince = backlogPersistencePort.findOldestUpdatedAt(status),
        )
    }

    private companion object {
        // 저장되는 상태 가운데 발송이 끝나지 않은 것 (FAILED는 저장되지 않고 RETRY_WAIT나 DEAD로 이어짐)
        val IN_PROGRESS_STATUSES = listOf(
            NotificationStatus.REQUESTED,
            NotificationStatus.PROCESSING,
            NotificationStatus.RETRY_WAIT,
        )
    }
}
