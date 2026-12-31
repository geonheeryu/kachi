package me.rgunny.kachi.user.application.exception

import me.rgunny.kachi.user.domain.SubscriptionChannel

/**
 * 채널 주소가 그 채널의 형식이 아닐 때의 예외(받은 값은 메시지에 싣지 않음).
 */
class InvalidChannelAddressException(
    val channel: SubscriptionChannel,
    reason: String
) : RuntimeException(reason)
