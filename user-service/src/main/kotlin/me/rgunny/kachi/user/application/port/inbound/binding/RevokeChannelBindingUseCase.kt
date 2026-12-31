package me.rgunny.kachi.user.application.port.inbound.binding

import me.rgunny.kachi.user.application.port.inbound.binding.model.RevokeChannelBindingCommand

/**
 * 채널 바인딩의 주소를 지우고 REVOKED로 두는 유스케이스.
 */
interface RevokeChannelBindingUseCase {

    fun revoke(command: RevokeChannelBindingCommand)
}
