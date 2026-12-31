package me.rgunny.kachi.notification.application.port.outbound.operation.model

import java.time.Instant
import me.rgunny.kachi.notification.domain.NotificationOperationType

/**
 * 조작 기록 목록을 거르는 조건.
 *
 * @property type 조작의 종류(모든 종류면 null).
 * @property from 조작한 시각의 시작이며 이 시각을 포함한다.
 * @property until 조작한 시각의 끝이며 이 시각을 포함하지 않는다.
 */
data class NotificationOperationFilter(
    val type: NotificationOperationType?,
    val from: Instant,
    val until: Instant,
) {
    init {
        require(from < until) { "from must be before until" }
    }
}
