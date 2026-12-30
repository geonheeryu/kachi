package me.rgunny.kachi.user.application.port.inbound.subscription.model

import me.rgunny.kachi.user.domain.SubscriptionId
import me.rgunny.kachi.user.domain.UserId

/** 구독 삭제 요청. */
data class DeleteSubscriptionCommand(
    val subscriptionId: SubscriptionId,
    val userId: UserId
)
