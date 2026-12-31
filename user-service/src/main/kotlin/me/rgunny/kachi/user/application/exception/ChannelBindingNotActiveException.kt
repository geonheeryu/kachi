package me.rgunny.kachi.user.application.exception

import me.rgunny.kachi.user.domain.SubscriptionChannel
import me.rgunny.kachi.user.domain.UserId

/**
 * 구독하려는 채널의 바인딩이 없거나 ACTIVE가 아닐 때의 예외.
 */
class ChannelBindingNotActiveException(
    val userId: UserId,
    val channel: SubscriptionChannel
) : RuntimeException("연결된 채널이 아닙니다: channel=$channel")
