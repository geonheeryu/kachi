package me.rgunny.kachi.notification.routing.adapter.outbound.recipient.dto

/**
 * user-service internal API 응답 envelope.
 */
data class UserServiceApiResponse<T>(
    val success: Boolean,
    val data: T?,
)
