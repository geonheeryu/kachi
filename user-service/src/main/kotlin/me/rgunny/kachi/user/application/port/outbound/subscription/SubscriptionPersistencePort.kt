package me.rgunny.kachi.user.application.port.outbound.subscription

import me.rgunny.kachi.user.domain.KeywordId
import me.rgunny.kachi.user.domain.Subscription
import me.rgunny.kachi.user.domain.SubscriptionId
import me.rgunny.kachi.user.domain.UserId

/**
 * 구독 저장소 출력 포트.
 */
interface SubscriptionPersistencePort {
    fun findById(subscriptionId: SubscriptionId): Subscription?

    fun findAllByUserId(userId: UserId): List<Subscription>

    /**
     * 키워드의 enabled 구독 사용자를 [cursor] 다음부터 userId의 부호 없는 바이트 순으로 [limit]명 읽는 함수([cursor]가 null이면 처음부터).
     */
    fun findEnabledUserIdsByKeywordId(keywordId: KeywordId, cursor: UserId?, limit: Int): List<UserId>

    /** [keywordIds]와 [userIds]의 enabled 구독을 찾는 함수(순서는 정하지 않음). */
    fun findAllEnabledByKeywordIdsAndUserIds(keywordIds: Set<KeywordId>, userIds: Set<UserId>): List<Subscription>

    fun existsByUserIdAndKeywordId(userId: UserId, keywordId: KeywordId): Boolean

    fun save(subscription: Subscription): Subscription

    /**
     * 구독 한 건을 지우는 함수(이미 없어도 오류를 내지 않음).
     *
     * 같은 구독을 동시에 지우면 한쪽이 예외로 끝나므로 부르는 쪽이 구독한 사용자를 먼저 잠근다.
     */
    fun deleteById(subscriptionId: SubscriptionId)

    /** 다른 트랜잭션이 먼저 커밋한 것까지 사용자의 구독을 모두 지우는 함수. */
    fun deleteAllByUserId(userId: UserId)
}
