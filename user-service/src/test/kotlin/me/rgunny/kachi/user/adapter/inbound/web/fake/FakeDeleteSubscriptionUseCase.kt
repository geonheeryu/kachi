package me.rgunny.kachi.user.adapter.inbound.web.fake

import me.rgunny.kachi.user.application.port.inbound.subscription.DeleteSubscriptionUseCase
import me.rgunny.kachi.user.application.port.inbound.subscription.model.DeleteSubscriptionCommand

/**
 * 받은 커맨드를 [command]에 남기는 구독 삭제 유스케이스 대역.
 */
class FakeDeleteSubscriptionUseCase : DeleteSubscriptionUseCase {
    lateinit var command: DeleteSubscriptionCommand

    override fun delete(command: DeleteSubscriptionCommand) {
        this.command = command
    }
}
