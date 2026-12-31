package me.rgunny.kachi.user.application.port.inbound.internal.model

import me.rgunny.kachi.user.domain.UserId

/**
 * 수신자 조회 한 페이지([nextCursor]가 null이면 마지막 페이지).
 */
data class SubscriptionRecipientPageResult(
    val keywords: List<SubscriptionRecipientKeywordResult>,
    val recipients: List<SubscriptionRecipientResult>,
    val nextCursor: UserId?
) {

    companion object {

        fun empty(): SubscriptionRecipientPageResult {
            return SubscriptionRecipientPageResult(
                keywords = emptyList(),
                recipients = emptyList(),
                nextCursor = null
            )
        }
    }
}
