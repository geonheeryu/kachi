package me.rgunny.kachi.user.application.port.inbound.subscription

import me.rgunny.kachi.user.application.port.inbound.subscription.model.SubscriptionResult
import me.rgunny.kachi.user.application.port.inbound.subscription.model.UpdateSubscriptionCommand

/**
 * 키워드 구독 수정.
 */
interface UpdateSubscriptionUseCase {

    fun update(command: UpdateSubscriptionCommand): SubscriptionResult
}
