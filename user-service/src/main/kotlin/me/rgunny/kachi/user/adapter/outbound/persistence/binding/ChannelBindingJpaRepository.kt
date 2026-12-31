package me.rgunny.kachi.user.adapter.outbound.persistence.binding

import jakarta.persistence.LockModeType
import java.util.UUID
import me.rgunny.kachi.user.domain.ChannelBindingStatus
import me.rgunny.kachi.user.domain.SubscriptionChannel
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

/**
 * `channel_bindings` 테이블 Spring Data 저장소.
 */
interface ChannelBindingJpaRepository : JpaRepository<ChannelBindingJpaEntity, UUID> {
    fun findByUserIdAndChannel(userId: UUID, channel: SubscriptionChannel): ChannelBindingJpaEntity?

    fun findAllByUserId(userId: UUID): List<ChannelBindingJpaEntity>

    /** [status] 바인딩의 `user_id`, `channel` projection. */
    @Query(
        """
        select new me.rgunny.kachi.user.adapter.outbound.persistence.binding.ActiveChannelBindingRow(b.userId, b.channel)
        from ChannelBindingJpaEntity b
        where b.userId in :userIds and b.status = :status
        """
    )
    fun findChannelsByUserIdInAndStatus(
        @Param("userIds") userIds: Collection<UUID>,
        @Param("status") status: ChannelBindingStatus
    ): List<ActiveChannelBindingRow>

    @Query("select b.userId from ChannelBindingJpaEntity b where b.linkTokenHash = :linkTokenHash")
    fun findUserIdByLinkTokenHash(@Param("linkTokenHash") linkTokenHash: ByteArray): UUID?

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from ChannelBindingJpaEntity b where b.linkTokenHash = :linkTokenHash")
    fun findByLinkTokenHashForUpdate(@Param("linkTokenHash") linkTokenHash: ByteArray): ChannelBindingJpaEntity?

    @Modifying
    @Query("delete from ChannelBindingJpaEntity b where b.userId = :userId")
    fun deleteAllByUserId(@Param("userId") userId: UUID)
}
