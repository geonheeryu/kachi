package me.rgunny.kachi.user.adapter.outbound.persistence.admin

import me.rgunny.kachi.user.application.port.outbound.auth.AdminCredentialPersistencePort
import me.rgunny.kachi.user.domain.AdminCredential
import me.rgunny.kachi.user.domain.UserId
import org.springframework.stereotype.Repository

/**
 * 관리자 로그인 정보 저장소.
 */
@Repository
class AdminCredentialPersistenceAdapter(
    private val adminCredentialJpaRepository: AdminCredentialJpaRepository
) : AdminCredentialPersistencePort {

    override fun findByUserIdForUpdate(userId: UserId): AdminCredential? {
        return adminCredentialJpaRepository.findByUserIdForUpdate(userId.value)?.toDomain()
    }

    override fun save(credential: AdminCredential) {
        adminCredentialJpaRepository.save(AdminCredentialJpaEntity.from(credential))
    }

    override fun deleteByUserId(userId: UserId) {
        adminCredentialJpaRepository.deleteByUserId(userId.value)
    }
}
