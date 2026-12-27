package me.rgunny.kachi.user.application.service

import me.rgunny.kachi.user.application.exception.InactiveUserException
import me.rgunny.kachi.user.application.exception.UserNotFoundException
import me.rgunny.kachi.user.application.port.outbound.user.UserPersistencePort
import me.rgunny.kachi.user.domain.User
import me.rgunny.kachi.user.domain.UserId
import me.rgunny.kachi.user.domain.UserStatus
import org.springframework.stereotype.Service

/**
 * ACTIVE 사용자만 돌려주는 조회 component.
 */
@Service
class ActiveUserValidator(
    private val userPersistencePort: UserPersistencePort
) {

    fun get(userId: UserId): User {
        return requireActive(userId, userPersistencePort.findById(userId))
    }

    /**
     * 트랜잭션이 끝날 때까지 사용자의 탈퇴를 기다리게 하는 조회 함수.
     *
     * 사용자의 데이터를 새로 저장하는 명령은 이 함수로 읽어야 탈퇴가 지운 뒤에 다시 남지 않는다.
     */
    fun getForUpdate(userId: UserId): User {
        return requireActive(userId, userPersistencePort.findByIdForUpdate(userId))
    }

    private fun requireActive(userId: UserId, found: User?): User {
        val user = found ?: throw UserNotFoundException(userId)

        if (user.status != UserStatus.ACTIVE) {
            throw InactiveUserException(user.id, user.status)
        }

        return user
    }
}
