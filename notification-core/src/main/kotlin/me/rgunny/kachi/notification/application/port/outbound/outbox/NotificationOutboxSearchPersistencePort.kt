package me.rgunny.kachi.notification.application.port.outbound.outbox

import me.rgunny.kachi.notification.application.port.outbound.outbox.model.NotificationOutboxSearchCursor
import me.rgunny.kachi.notification.application.port.outbound.outbox.model.NotificationOutboxSearchFilter
import me.rgunny.kachi.notification.domain.NotificationOutbox

/**
 * 관리자가 고른 조건으로 알림 outbox를 찾는 출력 포트.
 */
interface NotificationOutboxSearchPersistencePort {

    /**
     * [filter]에 모두 드는 outbox를 [after] 다음부터(null이면 처음부터) 최근에 만든 순으로 찾는 함수.
     */
    suspend fun search(
        filter: NotificationOutboxSearchFilter,
        after: NotificationOutboxSearchCursor?,
        size: Int,
    ): List<NotificationOutbox>
}
