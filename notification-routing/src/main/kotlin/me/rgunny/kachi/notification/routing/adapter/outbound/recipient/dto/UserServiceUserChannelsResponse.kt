package me.rgunny.kachi.notification.routing.adapter.outbound.recipient.dto

/**
 * 역할별 수신자 조회 응답의 사용자 한 명과 그 사용자가 받을 수 있는 채널.
 */
data class UserServiceUserChannelsResponse(
    val userId: String,
    val channels: List<String>,
)
