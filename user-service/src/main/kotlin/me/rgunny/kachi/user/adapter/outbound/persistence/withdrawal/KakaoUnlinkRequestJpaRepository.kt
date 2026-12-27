package me.rgunny.kachi.user.adapter.outbound.persistence.withdrawal

import java.time.Instant
import java.util.UUID
import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param

/**
 * `kakao_unlink_requests` 테이블 Spring Data 저장소.
 *
 * 행의 lock은 primary key로만 잡는다.
 * unique index로도 잡으면 연결 해제와 재가입이 같은 행을 지울 때 deadlock이 난다.
 */
interface KakaoUnlinkRequestJpaRepository : JpaRepository<KakaoUnlinkRequestJpaEntity, UUID> {

    @Query("select r from KakaoUnlinkRequestJpaEntity r order by r.requestedAt, r.userId")
    fun findOldest(limit: Limit): List<KakaoUnlinkRequestJpaEntity>

    @Query(
        """
        select r from KakaoUnlinkRequestJpaEntity r
        where r.requestedAt > :requestedAt or (r.requestedAt = :requestedAt and r.userId > :userId)
        order by r.requestedAt, r.userId
        """
    )
    fun findOldestAfter(
        @Param("requestedAt") requestedAt: Instant,
        @Param("userId") userId: UUID,
        limit: Limit
    ): List<KakaoUnlinkRequestJpaEntity>

    @Query("select * from kakao_unlink_requests where user_id = :userId for update skip locked", nativeQuery = true)
    fun findByUserIdForUpdateSkipLocked(@Param("userId") userId: UUID): KakaoUnlinkRequestJpaEntity?

    @Query("select r.userId from KakaoUnlinkRequestJpaEntity r where r.kakaoMemberId = :kakaoMemberId")
    fun findUserIdByKakaoMemberId(@Param("kakaoMemberId") kakaoMemberId: String): UUID?

    @Modifying
    @Query("delete from KakaoUnlinkRequestJpaEntity r where r.userId = :userId")
    fun deleteByUserId(@Param("userId") userId: UUID)
}
