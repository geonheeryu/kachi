package me.rgunny.kachi.user.application.exception

import me.rgunny.kachi.user.domain.SubscriptionId
import me.rgunny.kachi.user.domain.UserId

/**
 * 구독은 있으나 요청 사용자의 것이 아닐 때의 예외.
 */
class SubscriptionAccessDeniedException(
    val subscriptionId: SubscriptionId,
    val userId: UserId
) : RuntimeException("구독에 접근할 수 없습니다: subscriptionId=${subscriptionId.value}, userId=${userId.value}")
