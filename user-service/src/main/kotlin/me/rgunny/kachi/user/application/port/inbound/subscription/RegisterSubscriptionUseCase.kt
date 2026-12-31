package me.rgunny.kachi.user.application.port.inbound.subscription

import me.rgunny.kachi.user.application.port.inbound.subscription.model.RegisterSubscriptionCommand
import me.rgunny.kachi.user.application.port.inbound.subscription.model.SubscriptionResult

/**
 * 키워드 구독 등록.
 */
interface RegisterSubscriptionUseCase {

    fun register(command: RegisterSubscriptionCommand): SubscriptionResult
}
