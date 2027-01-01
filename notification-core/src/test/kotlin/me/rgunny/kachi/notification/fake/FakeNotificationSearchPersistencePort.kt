package me.rgunny.kachi.notification.fake

import me.rgunny.kachi.notification.application.port.outbound.notification.NotificationSearchPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.notification.model.NotificationSearchCursor
import me.rgunny.kachi.notification.application.port.outbound.notification.model.NotificationSearchFilter
import me.rgunny.kachi.notification.domain.Notification

/**
 * 최근 순으로 넣은 알림을 조건으로 거르지 않고 나눠 돌려주는 [NotificationSearchPersistencePort]의 대역.
 */
class FakeNotificationSearchPersistencePort(
    private val notifications: List<Notification>,
) : NotificationSearchPersistencePort {

    /**
     * 받은 조건과 이어 읽을 위치.
     */
    val searched = mutableListOf<Pair<NotificationSearchFilter, NotificationSearchCursor?>>()

    override suspend fun search(
        filter: NotificationSearchFilter,
        after: NotificationSearchCursor?,
        size: Int,
    ): List<Notification> {
        searched += filter to after

        return notifications
            .dropWhile { after != null && NotificationSearchCursor(it.requestedAt, it.id) != after }
            .drop(if (after == null) 0 else 1)
            .take(size)
    }
}
