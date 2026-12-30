package me.rgunny.kachi.user.application.service

import me.rgunny.kachi.user.application.exception.AdminLoginFailedException
import me.rgunny.kachi.user.application.port.inbound.admin.LoginAdminUseCase
import me.rgunny.kachi.user.application.port.inbound.admin.model.LoginAdminCommand
import me.rgunny.kachi.user.application.port.inbound.admin.model.LoginAdminResult
import me.rgunny.kachi.user.application.port.outbound.auth.PasswordHashPort
import me.rgunny.kachi.user.application.port.outbound.auth.TokenPort
import me.rgunny.kachi.user.application.token.TokenRole
import me.rgunny.kachi.user.domain.AdminLoginId
import me.rgunny.kachi.user.domain.AdminPassword
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * 관리자의 비밀번호를 확인하고 access token을 발급하는 서비스.
 *
 * 트랜잭션 밖에서 부르는 것이 전제다.
 * 부르는 쪽의 트랜잭션에 합류하면 실패할 때 시도 횟수도 롤백된다.
 */
@Service
class AdminLoginService(
    private val adminLoginRecorder: AdminLoginRecorder,
    private val passwordHashPort: PasswordHashPort,
    private val tokenPort: TokenPort
) : LoginAdminUseCase {

    override fun login(command: LoginAdminCommand): LoginAdminResult {
        // 1. 로그인 아이디가 다르거나 거부 중이면 해시를 계산하지 않고 거부한다.
        val loginId = loginIdOf(command)?.takeIf(adminLoginRecorder::canAttempt) ?: throw AdminLoginFailedException()

        // 2. 비밀번호를 비교하기 전에 시도 한 번을 센다. 그 사이에 거부가 시작됐으면 거부한다.
        val admin = adminLoginRecorder.recordAttempt(loginId) ?: throw AdminLoginFailedException()

        // 3. 비밀번호를 확인한다.
        val password = passwordOf(command)
        if (password == null || !passwordHashPort.matches(password, admin.passwordHash)) {
            admin.lockedUntil?.let { log.warn("Admin login locked adminId={} until={}", admin.id, it) }
            throw AdminLoginFailedException()
        }

        // 4. 시도 횟수를 지운다.
        adminLoginRecorder.recordSuccess(admin)

        // 5. access token만 발급한다.
        val accessToken = tokenPort.issueAccessToken(admin.id, TokenRole.ADMIN)
        log.info("Admin logged in adminId={}", admin.id)

        return LoginAdminResult(accessToken = accessToken.value, accessTokenExpiresAt = accessToken.expiresAt)
    }

    private fun loginIdOf(command: LoginAdminCommand): AdminLoginId? {
        return try {
            AdminLoginId.of(command.loginId)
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
