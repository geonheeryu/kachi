package me.rgunny.kachi.gateway.adapter.outbound.auth.dto

/**
 * 인증 API의 실패 응답.
 */
data class AuthErrorResponse(
    val error: AuthErrorData
)
