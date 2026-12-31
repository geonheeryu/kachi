package me.rgunny.kachi.user.application.port.inbound.binding.model

import me.rgunny.kachi.user.domain.SubscriptionChannel
import me.rgunny.kachi.user.domain.UserId

/**
 * 주소를 직접 받는 채널의 바인딩 등록 요청([webhookUrl]은 사용자가 입력한 원문).
 */
data class RegisterWebhookBindingCommand(
    val userId: UserId,
    val channel: SubscriptionChannel,
    val webhookUrl: String
)
