package me.rgunny.kachi.notification.application.port.outbound.notification

import java.time.Instant
import me.rgunny.kachi.notification.application.port.outbound.notification.model.StalledNotification
import me.rgunny.kachi.notification.application.port.outbound.notification.model.StalledNotificationCursor
import me.rgunny.kachi.notification.domain.Notification
import me.rgunny.kachi.notification.domain.NotificationOperation
import me.rgunny.kachi.notification.domain.NotificationOutbox

/**
 * 멈춘 알림의 조회와, 자동 재발행·운영자의 outbox 복구·기한 종료의 저장을 맡는 출력 포트.
 *
 * 두 저장은 알림의 상태와 `lastTransitionAt`이 [Notification] `previous`와 같을 때만 성공한다.
 * 발행이 끝나지 않은 outbox의 확인은 동시에 들어오는 outbox를 막지 못한다.
 * outbox를 만들거나 되살리는 다른 경로도 같은 트랜잭션에서 알림을 조건부로 갱신해야 한다.
 */
interface NotificationRepublishPersistencePort {

    /**
     * [Notification.STALLED_STATUSES]에 [enteredBefore]보다 먼저 들어온 알림을 조회하는 함수.
     *
     * `lastTransitionAt`과 식별자의 오름차순이고 [after] 다음부터 돌려준다.
     * 발행이 끝나지 않은 outbox가 여럿이면 `PENDING`이나 `PUBLISHING`인 것을 `DEAD`보다 먼저 고른다.
     */
    suspend fun findStalled(
        enteredBefore: Instant,
        after: StalledNotificationCursor?,
        limit: Int,
    ): List<StalledNotification>

    /**
     * `REQUESTED`로 되돌린 알림, 전이 이력, `PENDING` outbox를 한 트랜잭션에 저장하는 함수.
     *
     * [outbox]와 식별자가 같은 `DEAD` 행이 있으면 그 행을 되살린다.
     * 식별자가 같은 행도 발행이 끝나지 않은 행도 없으면 새로 넣는다.
     * 둘 다 아니거나, 이 알림의 `PENDING`이나 `PUBLISHING` outbox가 있거나, 알림이 [previous]와 다르면 아무것도 바꾸지 않고 false를 반환한다.
     */
    suspend fun saveRequested(
        notification: Notification,
        previous: Notification,
        outbox: NotificationOutbox,
    ): Boolean

    /**
     * 관리자가 복구한 outbox와 그 알림을 복구의 기록과 한 트랜잭션에 저장하는 함수.
     *
     * [outbox]와 식별자가 같은 `DEAD` 행이 있으면 그 행을 되살린다.
     * 식별자가 같은 행도 발행이 끝나지 않은 행도 없으면 새로 넣는다.
     * 둘 다 아니거나, 이 알림의 `PENDING`이나 `PUBLISHING` outbox가 있거나, 알림이 [previous]와 다르면 [operation]을 포함해 아무것도 저장하지 않고 false를 반환한다.
     */
    suspend fun saveRequested(
        notification: Notification,
        previous: Notification,
        outbox: NotificationOutbox,
        operation: NotificationOperation,
    ): Boolean

    /**
     * `DEAD`로 끝낸 알림과 전이 이력을 한 트랜잭션에 저장하는 함수.
     *
     * `PENDING`이나 `PUBLISHING` outbox가 있거나 알림이 [previous]와 다르면 아무것도 바꾸지 않고 false를 반환한다.
     */
    suspend fun saveExpired(
        notification: Notification,
        previous: Notification,
    ): Boolean
}
