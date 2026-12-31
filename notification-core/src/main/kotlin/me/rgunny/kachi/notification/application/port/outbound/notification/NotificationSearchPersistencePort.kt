package me.rgunny.kachi.notification.application.port.outbound.notification

import me.rgunny.kachi.notification.application.port.outbound.notification.model.NotificationSearchCursor
import me.rgunny.kachi.notification.application.port.outbound.notification.model.NotificationSearchFilter
import me.rgunny.kachi.notification.domain.Notification

/**
 * 관리자가 고른 조건으로 알림을 찾는 출력 포트.
 */
interface NotificationSearchPersistencePort {

    /**
     * [filter]에 모두 드는 알림을 최근에 접수한 순으로 찾는 함수.
     *
     * 접수 시각이 같으면 식별자의 내림차순이다.
     * 이 순서에서 [after] 다음 알림부터 돌려주고, null이면 처음부터 돌려준다.
     */
    suspend fun search(
        filter: NotificationSearchFilter,
        after: NotificationSearchCursor?,
        size: Int,
    ): List<Notification>
}
