package me.rgunny.kachi.notification.application.service.operation

import me.rgunny.kachi.notification.application.port.inbound.operation.ListNotificationOperationsUseCase
import me.rgunny.kachi.notification.application.port.inbound.operation.model.NotificationOperationPage
import me.rgunny.kachi.notification.application.port.inbound.operation.model.NotificationOperationQuery
import me.rgunny.kachi.notification.application.port.inbound.operation.model.NotificationOperationSummary
import me.rgunny.kachi.notification.application.port.outbound.operation.NotificationOperationPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.operation.model.NotificationOperationCursor

/**
 * 관리자의 조작 기록을 나눠 조회하는 서비스.
 */
class ListNotificationOperationsService(
    private val operationPersistencePort: NotificationOperationPersistencePort,
) : ListNotificationOperationsUseCase {

    override suspend fun list(query: NotificationOperationQuery): NotificationOperationPage {
        // 다음 페이지가 있는지 알려고 하나 더 읽음
        val found = operationPersistencePort.find(query.filter, query.after, query.size + 1)
        val page = found.take(query.size)

        return NotificationOperationPage(
            operations = page.map(NotificationOperationSummary::from),
            next = page.lastOrNull()
                ?.takeIf { found.size > query.size }
                ?.let { NotificationOperationCursor(it.operatedAt, it.id) },
        )
    }
}
