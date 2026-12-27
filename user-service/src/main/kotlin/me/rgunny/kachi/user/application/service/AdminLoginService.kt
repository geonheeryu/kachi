package me.rgunny.kachi.user.application.service

import me.rgunny.kachi.user.application.exception.AdminLoginFailedException
import me.rgunny.kachi.user.application.port.inbound.admin.LoginAdminUseCase
import me.rgunny.kachi.user.application.port.inbound.admin.model.LoginAdminCommand
import me.rgunny.kachi.user.application.port.inbound.admin.model.LoginAdminResult
import me.rgunny.kachi.user.application.port.outbound.auth.PasswordHashPort
import me.rgunny.kachi.user.application.port.outbound.auth.TokenPort
import me.rgunny.kachi.user.domain.AdminPassword
import me.rgunny.kachi.user.domain.Email
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * 관리자의 비밀번호를 확인하고 access token을 발급하는 서비스.
 */
@Service
class AdminLoginService(
    private val adminLoginRecorder: AdminLoginRecorder,
    private val passwordHashPort: PasswordHashPort,
    private val tokenPort: TokenPort
) : LoginAdminUseCase {

    private val decoyPassword = AdminPassword.of("decoy-admin-password")

    /** 비교할 로그인 정보가 없는 요청에 쓰는 해시. */
    private val decoyHash = passwordHashPort.hash(decoyPassword)

    override fun login(command: LoginAdminCommand): LoginAdminResult {
        // 1. 관리자를 찾아 시도 한 번을 센다.
        val credential = emailOf(command)?.let(adminLoginRecorder::recordAttempt)

        // 2. 비밀번호를 확인한다. 비교할 값이 없어도 해시를 한 번 계산해 걸리는 시간을 맞춘다.
        val password = passwordOf(command)
        val matched = passwordHashPort.matches(password ?: decoyPassword, credential?.passwordHash ?: decoyHash)
        if (credential == null || password == null || !matched) {
            credential?.lockedUntil?.let { log.warn("Admin login locked userId={} until={}", credential.userId, it) }
            throw AdminLoginFailedException()
        }

        // 3. 시도 횟수를 지우고 로그인 시각을 기록한다.
        val admin = adminLoginRecorder.recordSuccess(credential)

        // 4. access token만 발급한다.
        val accessToken = tokenPort.issueAccessToken(admin.id, admin.role)
        log.info("Admin logged in userId={}", admin.id)

        return LoginAdminResult(accessToken = accessToken.value, accessTokenExpiresAt = accessToken.expiresAt)
    }

    private fun emailOf(command: LoginAdminCommand): Email? {
        return try {
            Email.of(command.email)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun passwordOf(command: LoginAdminCommand): AdminPassword? {
        return try {
            AdminPassword.of(command.password)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    companion object {
        private val log = LoggerFactory.getLogger(AdminLoginService::class.java)
    }
}
