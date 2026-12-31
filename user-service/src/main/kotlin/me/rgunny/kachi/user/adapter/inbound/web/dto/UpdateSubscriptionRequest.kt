package me.rgunny.kachi.user.adapter.inbound.web.dto

import jakarta.validation.constraints.Size
import me.rgunny.kachi.user.domain.SubscriptionChannel

/**
 * 구독 수정 요청.
 */
data class UpdateSubscriptionRequest(

    // 생략(null)하면 변경 없음
    @field:Size(min = 1)
    val channels: Set<SubscriptionChannel>? = null,

    val enabled: Boolean? = null
)
