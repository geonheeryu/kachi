package me.rgunny.kachi.notification.fake

import me.rgunny.kachi.notification.application.port.outbound.outbox.NotificationOutboxSearchPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.outbox.model.NotificationOutboxSearchCursor
import me.rgunny.kachi.notification.application.port.outbound.outbox.model.NotificationOutboxSearchFilter
import me.rgunny.kachi.notification.domain.NotificationOutbox

/**
 * 최근 순으로 넣은 행을 조건으로 거르지 않고 나눠 돌려주는 [NotificationOutboxSearchPersistencePort]의 대역.
 */
class FakeNotificationOutboxSearchPersistencePort(
    private val outboxes: List<NotificationOutbox>,
) : NotificationOutboxSearchPersistencePort {

    /**
     * 받은 조건과 이어 읽을 위치.
     */
    val searched = mutableListOf<Pair<NotificationOutboxSearchFilter, NotificationOutboxSearchCursor?>>()

    override suspend fun search(
        filter: NotificationOutboxSearchFilter,
        after: NotificationOutboxSearchCursor?,
        size: Int,
    ): List<NotificationOutbox> {
        searched += filter to after

        return outboxes
            .dropWhile { after != null && NotificationOutboxSearchCursor(it.createdAt, it.id) != after }
            .drop(if (after == null) 0 else 1)
            .take(size)
    }
}
