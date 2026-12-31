package me.rgunny.kachi.user.application.port.inbound.subscription.model

import me.rgunny.kachi.user.domain.UserId

/**
 * 내 구독 목록 질의.
 */
data class ListSubscriptionsQuery(
    val userId: UserId
)
