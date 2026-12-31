package me.rgunny.kachi.notification.routing.adapter.outbound.recipient.dto

/**
 * 구독 수신자 조회 요청 body([cursor]가 null이면 첫 페이지).
 */
data class UserServiceRecipientSearchRequest(
    val keywords: List<String>,
    val cursor: String?,
    val limit: Int,
)
