package me.rgunny.kachi.user.application.port.inbound.subscription

import me.rgunny.kachi.user.application.port.inbound.subscription.model.SubscriptionResult
import me.rgunny.kachi.user.application.port.inbound.subscription.model.UpdateSubscriptionCommand

/**
 * 키워드 구독을 수정하는 유스케이스.
 */
interface UpdateSubscriptionUseCase {

    fun update(command: UpdateSubscriptionCommand): SubscriptionResult
}
