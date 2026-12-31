package me.rgunny.kachi.user.adapter.inbound.web.fake

import me.rgunny.kachi.user.application.port.inbound.internal.FindSubscriptionRecipientsUseCase
import me.rgunny.kachi.user.application.port.inbound.internal.model.FindSubscriptionRecipientsQuery
import me.rgunny.kachi.user.application.port.inbound.internal.model.SubscriptionRecipientPageResult
import me.rgunny.kachi.user.domain.CanonicalKey

/**
 * [result]를 돌려주고 질의를 [query]에 남기는 구독 수신자 조회 유스케이스 대역.
 */
class FakeFindSubscriptionRecipientsUseCase : FindSubscriptionRecipientsUseCase {
    var result: SubscriptionRecipientPageResult = SubscriptionRecipientPageResult.empty()
    var query: FindSubscriptionRecipientsQuery? = null

    override fun findRecipients(query: FindSubscriptionRecipientsQuery): SubscriptionRecipientPageResult {
        this.query = query
        query.keywords.forEach(CanonicalKey::of)

        return result
    }
}
