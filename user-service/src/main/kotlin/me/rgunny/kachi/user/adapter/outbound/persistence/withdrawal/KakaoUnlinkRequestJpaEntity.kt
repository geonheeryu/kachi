package me.rgunny.kachi.user.adapter.outbound.persistence.withdrawal

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant
import java.util.UUID
import me.rgunny.kachi.user.domain.KakaoUnlinkRequest
import me.rgunny.kachi.user.domain.ProviderUserId
import me.rgunny.kachi.user.domain.UserId

/**
 * `kakao_unlink_requests` 테이블.
 */
@Entity
@Table(name = "kakao_unlink_requests")
class KakaoUnlinkRequestJpaEntity(

    @Id
    @Column(name = "user_id", nullable = false, columnDefinition = "BINARY(16)")
    val userId: UUID,

    @Column(name = "kakao_member_id", nullable = false, length = 255)
    val kakaoMemberId: String,

    @Column(name = "requested_at", nullable = false)
    val requestedAt: Instant
) {

    companion object {
        fun from(request: KakaoUnlinkRequest): KakaoUnlinkRequestJpaEntity {
            return KakaoUnlinkRequestJpaEntity(
                userId = request.userId.value,
                kakaoMemberId = request.kakaoMemberId.value,
                requestedAt = request.requestedAt
            )
        }
    }

    fun toDomain(): KakaoUnlinkRequest {
        return KakaoUnlinkRequest.restore(
            userId = UserId.of(userId),
            kakaoMemberId = ProviderUserId.of(kakaoMemberId),
            requestedAt = requestedAt
        )
    }
}
