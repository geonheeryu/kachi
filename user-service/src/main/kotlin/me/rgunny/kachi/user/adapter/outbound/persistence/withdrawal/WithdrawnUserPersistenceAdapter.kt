package me.rgunny.kachi.user.adapter.outbound.persistence.withdrawal

import me.rgunny.kachi.user.application.port.outbound.withdrawal.WithdrawnUserPersistencePort
import me.rgunny.kachi.user.domain.WithdrawnUser
import org.springframework.stereotype.Repository

/**
 * 탈퇴한 사용자 저장소.
 */
@Repository
class WithdrawnUserPersistenceAdapter(
    private val withdrawnUserJpaRepository: WithdrawnUserJpaRepository
) : WithdrawnUserPersistencePort {

    override fun save(withdrawnUser: WithdrawnUser) {
        withdrawnUserJpaRepository.save(WithdrawnUserJpaEntity.from(withdrawnUser))
    }
}
