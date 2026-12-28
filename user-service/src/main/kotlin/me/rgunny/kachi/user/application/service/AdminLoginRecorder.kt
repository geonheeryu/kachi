package me.rgunny.kachi.user.application.service

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.user.application.exception.AdminLoginFailedException
import me.rgunny.kachi.user.application.port.outbound.auth.AdminPersistencePort
import me.rgunny.kachi.user.domain.Admin
import me.rgunny.kachi.user.domain.AdminLoginId
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * 관리자 로그인의 시도와 성공을 저장하는 component.
 */
@Service
class AdminLoginRecorder(
    private val adminPersistencePort: AdminPersistencePort,
    private val clock: Clock
) {

    /** 시도 한 번을 세고 비밀번호를 비교할 관리자를 돌려주는 함수(아이디가 다르거나 거부 중이면 null). */
    @Transactional
    fun recordAttempt(loginId: AdminLoginId): Admin? {
        val now = Instant.now(clock)
        val admin = adminPersistencePort.findForUpdate()
            ?.takeIf { it.loginId == loginId && !it.isLocked(now) }
            ?: return null

        return admin.attempt(now).also(adminPersistencePort::save)
    }

    /** 비밀번호를 확인한 관리자의 시도 횟수를 지우는 함수. */
    @Transactional
    fun recordSuccess(verified: Admin) {
        val admin = adminPersistencePort.findForUpdate()
        if (admin?.loginId != verified.loginId || admin.passwordHash != verified.passwordHash) {
            throw AdminLoginFailedException()
        }

        adminPersistencePort.save(admin.succeed())
    }
}
