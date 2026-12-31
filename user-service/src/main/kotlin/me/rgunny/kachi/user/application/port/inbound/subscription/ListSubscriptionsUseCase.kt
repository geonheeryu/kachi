package me.rgunny.kachi.user.application.port.inbound.subscription

import me.rgunny.kachi.user.application.port.inbound.subscription.model.ListSubscriptionsQuery
import me.rgunny.kachi.user.application.port.inbound.subscription.model.SubscriptionResult

/**
 * 내 구독 목록 조회.
 */
interface ListSubscriptionsUseCase {

    fun list(query: ListSubscriptionsQuery): List<SubscriptionResult>
}
