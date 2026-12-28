package me.rgunny.kachi.notification.worker.adapter.outbound.recipient

/**
 * user-service internal API 응답 envelope.
 */
data class UserServiceApiResponse<T>(
    val success: Boolean,
    val data: T?,
    val error: UserServiceApiError?,
)
