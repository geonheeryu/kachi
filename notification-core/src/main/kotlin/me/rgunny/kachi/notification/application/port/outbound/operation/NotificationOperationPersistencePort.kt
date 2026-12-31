package me.rgunny.kachi.notification.application.port.outbound.operation

import me.rgunny.kachi.notification.application.port.outbound.operation.model.NotificationOperationCursor
import me.rgunny.kachi.notification.application.port.outbound.operation.model.NotificationOperationFilter
import me.rgunny.kachi.notification.domain.NotificationOperation

/**
 * 관리자의 조작 기록을 조회하는 출력 포트.
 *
 * 기록은 조작을 저장하는 포트가 조작과 한 트랜잭션에 저장한다.
 */
interface NotificationOperationPersistencePort {

    /**
     * [filter]에 드는 기록을 최근에 조작한 순으로 조회하는 함수.
     *
     * 시각이 같으면 식별자의 내림차순이다.
     * 이 순서에서 [after] 다음 기록부터 돌려주고, null이면 처음부터 돌려준다.
     */
    suspend fun find(
        filter: NotificationOperationFilter,
        after: NotificationOperationCursor?,
        size: Int,
    ): List<NotificationOperation>
}
