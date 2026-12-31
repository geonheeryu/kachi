package me.rgunny.kachi.notification.application.port.outbound.dlt

import me.rgunny.kachi.notification.application.port.outbound.dlt.model.NotificationDltMessageSearchCursor
import me.rgunny.kachi.notification.application.port.outbound.dlt.model.NotificationDltMessageSearchFilter
import me.rgunny.kachi.notification.domain.NotificationDltMessage

/**
 * 관리자가 고른 조건으로 발송 DLT의 메시지를 찾는 출력 포트.
 */
interface NotificationDltMessageSearchPersistencePort {

    /**
     * [filter]에 모두 드는 DLT 메시지를 최근에 들어온 순으로 찾는 함수.
     *
     * 시각이 같으면 식별자의 내림차순이다.
     * 이 순서에서 [after] 다음 행부터 돌려주고, null이면 처음부터 돌려준다.
     */
    suspend fun search(
        filter: NotificationDltMessageSearchFilter,
        after: NotificationDltMessageSearchCursor?,
        size: Int,
    ): List<NotificationDltMessage>
}
