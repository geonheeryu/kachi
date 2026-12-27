package me.rgunny.kachi.user.application.service

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.user.application.port.outbound.user.UserPersistencePort
import me.rgunny.kachi.user.domain.User
import me.rgunny.kachi.user.domain.UserId
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * 로그인 시각을 사용자에 기록하는 component.
 */
@Service
class UserLoginRecorder(
    private val activeUserValidator: ActiveUserValidator,
    private val userPersistencePort: UserPersistencePort,
    private val clock: Clock,
) {

    @Transactional
    fun record(userId: UserId): User {
        val user = activeUserValidator.getForUpdate(userId)

        return userPersistencePort.save(user.recordLogin(Instant.now(clock)))
    }
}
