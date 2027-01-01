package me.rgunny.kachi.user.application.port.outbound.binding

import me.rgunny.kachi.user.application.port.outbound.binding.model.ActiveChannelBinding
import me.rgunny.kachi.user.domain.ChannelBinding
import me.rgunny.kachi.user.domain.ChannelBindingId
import me.rgunny.kachi.user.domain.LinkTokenHash
import me.rgunny.kachi.user.domain.SubscriptionChannel
import me.rgunny.kachi.user.domain.UserId

/**
 * 채널 바인딩 저장소 출력 포트(돌려주는 주소는 복호화된 평문).
 */
interface ChannelBindingPersistencePort {
    fun findById(id: ChannelBindingId): ChannelBinding?

    fun findByUserIdAndChannel(userId: UserId, channel: SubscriptionChannel): ChannelBinding?

    fun findAllByUserId(userId: UserId): List<ChannelBinding>

    /**
     * 주소를 읽지 않고 [userIds]의 ACTIVE 바인딩을 찾는 함수(순서는 정하지 않음).
     */
    fun findAllActiveByUserIds(userIds: Set<UserId>): List<ActiveChannelBinding>

    fun findUserIdByLinkTokenHash(linkTokenHash: LinkTokenHash): UserId?

    /**
     * 트랜잭션이 끝날 때까지 바인딩의 lock을 잡고 먼저 커밋된 상태에서 [linkTokenHash]를 가진 바인딩을 돌려주는 조회 함수.
     */
    fun findByLinkTokenHashForUpdate(linkTokenHash: LinkTokenHash): ChannelBinding?

    fun save(binding: ChannelBinding): ChannelBinding

    /** 다른 트랜잭션이 먼저 커밋한 것까지 사용자의 바인딩을 모두 지우는 함수. */
    fun deleteAllByUserId(userId: UserId)
}
