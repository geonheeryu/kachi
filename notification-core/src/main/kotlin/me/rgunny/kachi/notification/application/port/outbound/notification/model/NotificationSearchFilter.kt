package me.rgunny.kachi.notification.application.port.outbound.notification.model

import java.time.Instant
import me.rgunny.kachi.notification.domain.NotificationChannel
import me.rgunny.kachi.notification.domain.NotificationStatus

/**
 * 관리자가 알림을 찾는 조건.
 *
 * @property statuses 알림의 상태(비었으면 모든 상태).
 * @property channel 발송 채널(모든 채널이면 null).
 * @property recipientId 수신자(모든 수신자면 null).
 * @property failureReason 실패 사유에 든 글자이며 대소문자를 구분한다(사유로 거르지 않으면 null).
 * @property excludeResent 관리자가 이미 다시 보낸 알림을 뺄지 여부.
 * @property from 접수 시각의 시작이며 이 시각을 포함한다.
 * @property until 접수 시각의 끝이며 이 시각을 포함하지 않는다.
 */
data class NotificationSearchFilter(
    val statuses: Set<NotificationStatus>,
    val channel: NotificationChannel?,
    val recipientId: String?,
    val failureReason: String?,
    val excludeResent: Boolean,
    val from: Instant,
    val until: Instant,
) {
    init {
        require(from < until) { "from must be before until" }
        require(failureReason == null || failureReason.isNotBlank()) { "failureReason must not be blank" }
        // 저장소의 검색어에 넣을 수 없는 글자
        require(failureReason == null || '\u0000' !in failureReason) { "failureReason must not contain NUL" }
    }

    /**
     * 조건에 맞는 알림이 있을 수 있는 상태.
     *
     * 발송된 알림에는 실패 사유가 없다.
     */
    val searchedStatuses: Set<NotificationStatus>
        get() {
            val selected = statuses.ifEmpty { NotificationStatus.entries.toSet() }
            return if (failureReason == null) selected else selected - NotificationStatus.SENT
        }
}
