package me.rgunny.kachi.user.application.service.fake

import me.rgunny.kachi.user.application.port.outbound.withdrawal.WithdrawnUserPersistencePort
import me.rgunny.kachi.user.domain.UserId
import me.rgunny.kachi.user.domain.WithdrawnUser

/**
 * 탈퇴한 사용자를 메모리에 저장하는 fake.
 */
class FakeWithdrawnUserPersistencePort : WithdrawnUserPersistencePort {

    private val withdrawnUsers = mutableMapOf<UserId, WithdrawnUser>()

    override fun save(withdrawnUser: WithdrawnUser) {
        withdrawnUsers[withdrawnUser.userId] = withdrawnUser
    }

    fun findAll(): List<WithdrawnUser> = withdrawnUsers.values.toList()
}
