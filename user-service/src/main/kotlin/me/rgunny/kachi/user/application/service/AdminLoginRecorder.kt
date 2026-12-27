package me.rgunny.kachi.user.application.service

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.user.application.exception.AdminLoginFailedException
import me.rgunny.kachi.user.application.port.outbound.auth.AdminCredentialPersistencePort
import me.rgunny.kachi.user.application.port.outbound.user.UserPersistencePort
import me.rgunny.kachi.user.domain.AdminCredential
import me.rgunny.kachi.user.domain.Email
import me.rgunny.kachi.user.domain.User
import me.rgunny.kachi.user.domain.UserRole
import me.rgunny.kachi.user.domain.UserStatus
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * 관리자 로그인의 시도와 성공을 저장하는 component.
 */
@Service
class AdminLoginRecorder(
    private val userPersistencePort: UserPersistencePort,
    private val adminCredentialPersistencePort: AdminCredentialPersistencePort,
    private val clock: Clock
) {

    /** 시도 한 번을 세고 비교할 로그인 정보를 돌려주는 함수(관리자가 없거나 거부 중이면 null). */
    @Transactional
    fun recordAttempt(email: Email): AdminCredential? {
        val now = Instant.now(clock)
        val admin = userPersistencePort.findByEmail(email)?.takeIf(::canLogin) ?: return null
        val credential = adminCredentialPersistencePort.findByUserIdForUpdate(admin.id)
            ?.takeUnless { it.isLocked(now) }
            ?: return null

        val attempted = credential.attempt(now)
        adminCredentialPersistencePort.save(attempted)
        if (attempted.isLocked(now)) {
            log.warn("Admin login locked userId={} until={}", admin.id, attempted.lockedUntil)
        }

        return attempted
    }

    /**
     * 시도 횟수를 지우고 로그인 시각을 기록하는 함수.
     *
     * 비밀번호를 확인하는 동안 관리자가 지워졌거나 해시가 바뀌었으면 [AdminLoginFailedException]을 던진다.
     */
    @Transactional
    fun recordSuccess(verified: AdminCredential): User {
        val admin = userPersistencePort.findByIdForUpdate(verified.userId)?.takeIf(::canLogin)
        val credential = adminCredentialPersistencePort.findByUserIdForUpdate(verified.userId)
        if (admin == null || credential?.passwordHash != verified.passwordHash) {
            throw AdminLoginFailedException()
        }

        adminCredentialPersistencePort.save(credential.succeed())

        return userPersistencePort.save(admin.recordLogin(Instant.now(clock)))
    }

    private fun canLogin(user: User): Boolean = user.role == UserRole.ADMIN && user.status == UserStatus.ACTIVE

    companion object {
        private val log = LoggerFactory.getLogger(AdminLoginRecorder::class.java)
    }
}
