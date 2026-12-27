package me.rgunny.kachi.user.application.service.fake

import me.rgunny.kachi.user.application.port.outbound.auth.AdminCredentialPersistencePort
import me.rgunny.kachi.user.domain.AdminCredential
import me.rgunny.kachi.user.domain.UserId

/**
 * 메모리 관리자 로그인 정보 저장소.
 */
class FakeAdminCredentialPersistencePort : AdminCredentialPersistencePort {

    private val credentials = mutableMapOf<UserId, AdminCredential>()

    override fun findByUserIdForUpdate(userId: UserId): AdminCredential? = credentials[userId]

    override fun save(credential: AdminCredential) {
        credentials[credential.userId] = credential
    }

    override fun deleteByUserId(userId: UserId) {
        credentials.remove(userId)
    }
}
