package me.rgunny.kachi.notification.domain

import com.github.f4b6a3.uuid.UuidCreator
import java.util.UUID

/**
 * 관리자의 조작 기록 식별자.
 */
@JvmInline
value class NotificationOperationId private constructor(
    val id: UUID,
) {
    companion object {
        fun newId(): NotificationOperationId = NotificationOperationId(UuidCreator.getTimeOrderedEpoch())

        fun of(id: UUID): NotificationOperationId = NotificationOperationId(id)
    }
}
