package me.rgunny.kachi.notification.fake

import me.rgunny.kachi.notification.application.port.outbound.operation.NotificationOperationPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.operation.model.NotificationOperationCursor
import me.rgunny.kachi.notification.application.port.outbound.operation.model.NotificationOperationFilter
import me.rgunny.kachi.notification.domain.NotificationOperation

/**
 * [operations]를 최근 순으로 걸러 읽는 조작 기록 조회 포트.
 */
class FakeNotificationOperationPersistencePort(
    private val operations: List<NotificationOperation>,
) : NotificationOperationPersistencePort {

    override suspend fun find(
        filter: NotificationOperationFilter,
        after: NotificationOperationCursor?,
        size: Int,
    ): List<NotificationOperation> {
        return operations
            .filter { filter.type == null || it.type == filter.type }
            .filter { it.operatedAt >= filter.from && it.operatedAt < filter.until }
            .sortedWith(compareByDescending<NotificationOperation> { it.operatedAt }.thenByDescending { it.id.id })
            .dropWhile { after != null && NotificationOperationCursor(it.operatedAt, it.id) != after }
            .drop(if (after == null) 0 else 1)
            .take(size)
    }
}
