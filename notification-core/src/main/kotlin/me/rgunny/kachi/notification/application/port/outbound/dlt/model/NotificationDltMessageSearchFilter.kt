package me.rgunny.kachi.notification.application.port.outbound.dlt.model

import java.time.Instant
import me.rgunny.kachi.notification.domain.NotificationDltMessageStatus

/**
 * 관리자가 발송 DLT의 메시지를 찾는 조건.
 *
 * @property statuses DLT 메시지의 상태(비었으면 모든 상태).
 * @property from DLT에 들어간 시각의 시작이며 이 시각을 포함한다.
 * @property until DLT에 들어간 시각의 끝이며 이 시각을 포함하지 않는다.
 */
data class NotificationDltMessageSearchFilter(
    val statuses: Set<NotificationDltMessageStatus>,
    val from: Instant,
    val until: Instant,
) {
    init {
        require(from < until) { "from must be before until" }
    }
}
