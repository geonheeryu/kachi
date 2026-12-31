package me.rgunny.kachi.user.application.service

import me.rgunny.kachi.user.application.port.inbound.subscription.ListSubscriptionsUseCase
import me.rgunny.kachi.user.application.port.inbound.subscription.model.ListSubscriptionsQuery
import me.rgunny.kachi.user.application.port.inbound.subscription.model.SubscriptionResult
import me.rgunny.kachi.user.application.port.outbound.keyword.KeywordPersistencePort
import me.rgunny.kachi.user.application.port.outbound.subscription.SubscriptionPersistencePort
import org.springframework.stereotype.Service

/**
 * 내 구독 목록을 조회하는 서비스.
 */
@Service
class SubscriptionQueryService(
    private val subscriptionPersistencePort: SubscriptionPersistencePort,
    private val keywordPersistencePort: KeywordPersistencePort,
    private val activeUserValidator: ActiveUserValidator
) : ListSubscriptionsUseCase {

    override fun list(query: ListSubscriptionsQuery): List<SubscriptionResult> {
        activeUserValidator.get(query.userId)

        val subscriptions = subscriptionPersistencePort.findAllByUserId(query.userId)
            .sortedByDescending { it.registeredAt }
        val keywordsById = keywordPersistencePort.findAllByIds(subscriptions.map { it.keywordId }.toSet())
            .associateBy { it.id }

        return subscriptions.map { subscription ->
            val keyword = requireNotNull(keywordsById[subscription.keywordId]) {
                "구독이 참조하는 키워드가 없습니다: ${subscription.keywordId.value}"
            }
            SubscriptionResult.of(subscription, keyword)
        }
    }
}
