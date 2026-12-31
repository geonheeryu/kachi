package me.rgunny.kachi.user.application.service.fake

import me.rgunny.kachi.user.application.port.outbound.subscription.SubscriptionPersistencePort
import me.rgunny.kachi.user.domain.KeywordId
import me.rgunny.kachi.user.domain.Subscription
import me.rgunny.kachi.user.domain.SubscriptionId
import me.rgunny.kachi.user.domain.UserId
import java.nio.ByteBuffer
import java.util.Arrays

/**
 * 메모리 구독 저장소(userId는 `BINARY(16)` 컬럼처럼 부호 없는 바이트 순으로 비교).
 */
class FakeSubscriptionPersistencePort(
    subscriptions: List<Subscription> = emptyList()
) : SubscriptionPersistencePort {
    private val subscriptions = subscriptions.associateBy { it.id }.toMutableMap()
    val savedSubscriptions = mutableListOf<Subscription>()
    var existsCalled = false

    override fun findById(subscriptionId: SubscriptionId): Subscription? = subscriptions[subscriptionId]

    override fun findAllByUserId(userId: UserId): List<Subscription> = subscriptions.values.filter { it.userId == userId }

    override fun findEnabledUserIdsByKeywordId(keywordId: KeywordId, cursor: UserId?, limit: Int): List<UserId> {
        return subscriptions.values
            .filter { it.keywordId == keywordId && it.enabled }
            .map { it.userId }
            .filter { cursor == null || compareBytes(it, cursor) > 0 }
            .sortedWith { left, right -> compareBytes(left, right) }
            .take(limit)
    }

    override fun findAllEnabledByKeywordIdsAndUserIds(
        keywordIds: Set<KeywordId>,
        userIds: Set<UserId>
    ): List<Subscription> {
        return subscriptions.values.filter { it.keywordId in keywordIds && it.userId in userIds && it.enabled }
    }

    override fun existsByUserIdAndKeywordId(userId: UserId, keywordId: KeywordId): Boolean {
        existsCalled = true
        return subscriptions.values.any { it.userId == userId && it.keywordId == keywordId }
    }

    override fun save(subscription: Subscription): Subscription {
        savedSubscriptions += subscription
        subscriptions[subscription.id] = subscription
        return subscription
    }

    override fun deleteById(subscriptionId: SubscriptionId) {
        subscriptions.remove(subscriptionId)
    }

    override fun deleteAllByUserId(userId: UserId) {
        subscriptions.values.removeIf { it.userId == userId }
    }

    private fun compareBytes(left: UserId, right: UserId): Int {
        return Arrays.compareUnsigned(bytes(left), bytes(right))
    }

    private fun bytes(userId: UserId): ByteArray {
        return ByteBuffer.allocate(16)
            .putLong(userId.value.mostSignificantBits)
            .putLong(userId.value.leastSignificantBits)
            .array()
    }
}
