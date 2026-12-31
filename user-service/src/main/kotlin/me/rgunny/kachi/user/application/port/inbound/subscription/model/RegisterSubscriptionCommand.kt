package me.rgunny.kachi.user.application.port.inbound.subscription.model

import me.rgunny.kachi.user.domain.SubscriptionChannel
import me.rgunny.kachi.user.domain.UserId

/**
 * 키워드 구독 등록 요청([name]은 사용자가 입력한 원문).
 */
data class RegisterSubscriptionCommand(
    val userId: UserId,
    val name: String,
    val channels: Set<SubscriptionChannel>
)
