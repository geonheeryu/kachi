package me.rgunny.kachi.user.application.port.inbound.subscription

import me.rgunny.kachi.user.application.port.inbound.subscription.model.DeleteSubscriptionCommand

/**
 * 키워드 구독 삭제.
 */
interface DeleteSubscriptionUseCase {

    /**
     * 소유자의 구독 한 건을 지우는 함수.
     */
    fun delete(command: DeleteSubscriptionCommand)
}
