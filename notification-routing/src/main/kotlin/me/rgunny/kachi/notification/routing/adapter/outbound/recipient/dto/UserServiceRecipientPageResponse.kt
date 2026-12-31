package me.rgunny.kachi.notification.routing.adapter.outbound.recipient.dto

/**
 * 구독 수신자 조회 응답 data.
 */
data class UserServiceRecipientPageResponse(
    val keywords: List<UserServiceRecipientKeywordResponse>,
    val recipients: List<UserServiceRecipientResponse>,
    val nextCursor: String?,
)
