package me.rgunny.kachi.notification.routing.adapter.outbound.recipient.dto

/**
 * 구독 수신자 조회 요청 body.
 */
data class UserServiceRecipientSearchRequest(
    val keywords: List<String>,
    val cursor: String?,
    val limit: Int,
)
