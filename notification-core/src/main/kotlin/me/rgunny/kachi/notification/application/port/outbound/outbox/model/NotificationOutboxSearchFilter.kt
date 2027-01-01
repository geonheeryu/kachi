package me.rgunny.kachi.notification.application.port.outbound.outbox.model

import java.time.Instant
import me.rgunny.kachi.notification.domain.NotificationOutboxStatus

/**
 * 관리자가 알림 outbox를 찾는 조건.
 *
 * @property statuses outbox의 상태(비었으면 모든 상태).
 * @property from 만든 시각의 시작이며 이 시각을 포함한다.
 * @property until 만든 시각의 끝이며 이 시각을 포함하지 않는다.
 */
data class NotificationOutboxSearchFilter(
    val statuses: Set<NotificationOutboxStatus>,
    val from: Instant,
    val until: Instant,
) {
    init {
        require(from < until) { "from must be before until" }
    }
}
