package me.rgunny.kachi.notification.worker.adapter.outbound.recipient.dto

/**
 * user-service internal API 실패 응답의 오류.
 *
 * `message`에는 수신자 정보가 들어갈 수 있어 받지 않는다.
 */
data class UserServiceApiError(
    val code: String,
)
