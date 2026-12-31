package me.rgunny.kachi.user.adapter.inbound.web.fake

import me.rgunny.kachi.user.application.port.inbound.binding.RevokeChannelBindingUseCase
import me.rgunny.kachi.user.application.port.inbound.binding.model.RevokeChannelBindingCommand

/**
 * 받은 커맨드를 [command]에 남기는 바인딩 해지 유스케이스 대역.
 */
class FakeRevokeChannelBindingUseCase : RevokeChannelBindingUseCase {
    var exception: RuntimeException? = null
    lateinit var command: RevokeChannelBindingCommand

    override fun revoke(command: RevokeChannelBindingCommand) {
        exception?.let { throw it }
        this.command = command
    }
}
