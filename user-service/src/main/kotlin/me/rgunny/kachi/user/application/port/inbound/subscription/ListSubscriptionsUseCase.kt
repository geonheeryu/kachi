package me.rgunny.kachi.user.application.port.inbound.subscription

import me.rgunny.kachi.user.application.port.inbound.subscription.model.ListSubscriptionsQuery
import me.rgunny.kachi.user.application.port.inbound.subscription.model.SubscriptionResult

/**
 * 내 구독 목록을 조회하는 유스케이스.
 */
interface ListSubscriptionsUseCase {

    fun list(query: ListSubscriptionsQuery): List<SubscriptionResult>
}
