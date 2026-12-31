package me.rgunny.kachi.notification.fake

import me.rgunny.kachi.notification.application.port.outbound.dlt.NotificationDltMessageSearchPersistencePort
import me.rgunny.kachi.notification.application.port.outbound.dlt.model.NotificationDltMessageSearchCursor
import me.rgunny.kachi.notification.application.port.outbound.dlt.model.NotificationDltMessageSearchFilter
import me.rgunny.kachi.notification.domain.NotificationDltMessage

/**
 * 최근 순으로 넣은 행을 조건으로 거르지 않고 나눠 돌려주는 [NotificationDltMessageSearchPersistencePort]의 대역.
 */
class FakeNotificationDltMessageSearchPersistencePort(
    private val messages: List<NotificationDltMessage>,
) : NotificationDltMessageSearchPersistencePort {

    /**
     * 받은 조건과 이어 읽을 위치.
     */
    val searched = mutableListOf<Pair<NotificationDltMessageSearchFilter, NotificationDltMessageSearchCursor?>>()

    override suspend fun search(
        filter: NotificationDltMessageSearchFilter,
        after: NotificationDltMessageSearchCursor?,
        size: Int,
    ): List<NotificationDltMessage> {
        searched += filter to after

        return messages
            .dropWhile { after != null && NotificationDltMessageSearchCursor(it.deadLetteredAt, it.id) != after }
            .drop(if (after == null) 0 else 1)
            .take(size)
    }
}
