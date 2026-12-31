package me.rgunny.kachi.user.adapter.inbound.web.dto

import me.rgunny.kachi.user.application.port.inbound.internal.model.SubscriptionRecipientResult
import me.rgunny.kachi.user.domain.SubscriptionChannel

/**
 * 주소 없이 싣는 구독 수신자 조회 응답의 수신자 한 건([keywordIndexes]는 같은 응답 `keywords`의 위치).
 */
data class SubscriptionRecipientResponse(
    val userId: String,
    val channel: SubscriptionChannel,
    val keywordIndexes: List<Int>
) {

    companion object {

        fun from(result: SubscriptionRecipientResult): SubscriptionRecipientResponse {
            return SubscriptionRecipientResponse(
                userId = result.userId.value.toString(),
                channel = result.channel,
                keywordIndexes = result.keywordIndexes
            )
        }
    }
}
