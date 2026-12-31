package me.rgunny.kachi.user.application.port.inbound.binding.model

import me.rgunny.kachi.user.domain.SubscriptionChannel
import me.rgunny.kachi.user.domain.UserId

/**
 * 해지할 바인딩의 사용자와 채널.
 */
data class RevokeChannelBindingCommand(
    val userId: UserId,
    val channel: SubscriptionChannel
)
