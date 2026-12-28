package me.rgunny.kachi.notification.worker.adapter.outbound.recipient

import me.rgunny.kachi.notification.worker.adapter.outbound.recipient.dto.UserServiceApiError

/**
 * user-service internal API 응답 envelope.
 */
data class UserServiceApiResponse<T>(
    val success: Boolean,
    val data: T?,
    val error: UserServiceApiError?,
)
