package me.rgunny.kachi.notification.routing.adapter.outbound.recipient.dto

/**
 * 구독 수신자 조회 응답의 수신자 한 건([keywordIndexes]는 같은 응답 keywords의 위치).
 */
data class UserServiceRecipientResponse(
    val userId: String,
    val channel: String,
    val keywordIndexes: List<Int>,
)
