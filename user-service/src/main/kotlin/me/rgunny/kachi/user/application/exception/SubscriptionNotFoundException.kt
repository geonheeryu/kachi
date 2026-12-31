package me.rgunny.kachi.user.application.exception

import me.rgunny.kachi.user.domain.SubscriptionId

/**
 * 요청한 구독이 없을 때의 예외.
 */
class SubscriptionNotFoundException(
    val subscriptionId: SubscriptionId
) : RuntimeException("구독을 찾을 수 없습니다: ${subscriptionId.value}")
