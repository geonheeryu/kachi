package me.rgunny.kachi.user.adapter.outbound.persistence.auth

import me.rgunny.kachi.user.application.port.outbound.auth.AdminPersistencePort
import me.rgunny.kachi.user.domain.Admin
import me.rgunny.kachi.user.domain.UserId
import org.springframework.stereotype.Repository

/**
 * 관리자 저장소.
 */
@Repository
class AdminPersistenceAdapter(
    private val adminJpaRepository: AdminJpaRepository
) : AdminPersistencePort {

    override fun findId(): UserId? = adminJpaRepository.findAdminId()?.let(UserId::of)

    override fun find(): Admin? = adminJpaRepository.findAdmin()?.toDomain()

    override fun findForUpdate(): Admin? = adminJpaRepository.findForUpdate()?.toDomain()

    override fun save(admin: Admin) {
        adminJpaRepository.save(AdminJpaEntity.from(admin))
    }
}
