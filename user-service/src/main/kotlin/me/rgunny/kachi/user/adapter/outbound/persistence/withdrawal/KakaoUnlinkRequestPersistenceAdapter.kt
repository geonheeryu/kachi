package me.rgunny.kachi.user.adapter.outbound.persistence.withdrawal

import me.rgunny.kachi.user.application.port.outbound.withdrawal.KakaoUnlinkRequestPersistencePort
import me.rgunny.kachi.user.domain.KakaoUnlinkRequest
import me.rgunny.kachi.user.domain.ProviderUserId
import me.rgunny.kachi.user.domain.UserId
import org.springframework.data.domain.Limit
import org.springframework.stereotype.Repository

/**
 * 카카오 연결 해제 대기 저장소.
 */
@Repository
class KakaoUnlinkRequestPersistenceAdapter(
    private val kakaoUnlinkRequestJpaRepository: KakaoUnlinkRequestJpaRepository
) : KakaoUnlinkRequestPersistencePort {

    override fun save(request: KakaoUnlinkRequest) {
        kakaoUnlinkRequestJpaRepository.save(KakaoUnlinkRequestJpaEntity.from(request))
    }

    override fun findOldest(after: KakaoUnlinkRequest?, limit: Int): List<KakaoUnlinkRequest> {
        val entities = if (after == null) {
            kakaoUnlinkRequestJpaRepository.findOldest(Limit.of(limit))
        } else {
            kakaoUnlinkRequestJpaRepository.findOldestAfter(after.requestedAt, after.userId.value, Limit.of(limit))
        }
        return entities.map { it.toDomain() }
    }

    override fun findByUserIdForUpdateSkipLocked(userId: UserId): KakaoUnlinkRequest? {
        return kakaoUnlinkRequestJpaRepository.findByUserIdForUpdateSkipLocked(userId.value)?.toDomain()
    }

    override fun deleteByUserId(userId: UserId) {
        kakaoUnlinkRequestJpaRepository.deleteByUserId(userId.value)
    }

    override fun deleteByKakaoMemberId(kakaoMemberId: ProviderUserId) {
        val userId = kakaoUnlinkRequestJpaRepository.findUserIdByKakaoMemberId(kakaoMemberId.value) ?: return
        kakaoUnlinkRequestJpaRepository.deleteByUserId(userId)
    }
}
