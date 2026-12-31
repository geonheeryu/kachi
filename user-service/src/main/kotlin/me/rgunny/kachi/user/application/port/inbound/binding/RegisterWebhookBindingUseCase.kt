package me.rgunny.kachi.user.application.port.inbound.binding

import me.rgunny.kachi.user.application.port.inbound.binding.model.ChannelBindingResult
import me.rgunny.kachi.user.application.port.inbound.binding.model.RegisterWebhookBindingCommand

/**
 * 주소를 직접 받는 채널의 바인딩을 등록하는 유스케이스.
 */
interface RegisterWebhookBindingUseCase {

    fun register(command: RegisterWebhookBindingCommand): ChannelBindingResult
}
