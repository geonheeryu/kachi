package me.rgunny.kachi.user.application.service

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.user.application.exception.AdminLoginFailedException
import me.rgunny.kachi.user.application.port.inbound.admin.LoginAdminUseCase
import me.rgunny.kachi.user.application.port.inbound.admin.model.LoginAdminCommand
import me.rgunny.kachi.user.application.port.inbound.admin.model.LoginAdminResult
import me.rgunny.kachi.user.application.port.outbound.auth.AdminRefreshTokenStorePort
import me.rgunny.kachi.user.application.port.outbound.auth.PasswordHashPort
import me.rgunny.kachi.user.application.port.outbound.auth.TokenPort
import me.rgunny.kachi.user.application.port.outbound.auth.model.StoredAdminRefreshToken
import me.rgunny.kachi.user.application.token.IssuedToken
import me.rgunny.kachi.user.application.token.TokenRole
import me.rgunny.kachi.user.domain.Admin
import me.rgunny.kachi.user.domain.AdminLoginId
import me.rgunny.kachi.user.domain.AdminPassword
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * 관리자의 비밀번호를 확인하고 토큰을 발급하는 서비스.
 *
 * 부르는 쪽의 트랜잭션에 합류하면 실패할 때 시도 횟수도 롤백되므로 트랜잭션 밖에서 불러야 한다.
 */
@Service
class AdminLoginService(
    private val adminLoginRecorder: AdminLoginRecorder,
    private val passwordHashPort: PasswordHashPort,
    private val tokenPort: TokenPort,
    private val adminRefreshTokenStorePort: AdminRefreshTokenStorePort,
    private val clock: Clock
) : LoginAdminUseCase {

    override fun login(command: LoginAdminCommand): LoginAdminResult {
        // 1. 로그인 아이디가 다르거나 거부 중이면 해시를 계산하지 않고 거부한다.
        val loginId = loginIdOf(command)?.takeIf(adminLoginRecorder::canAttempt) ?: throw AdminLoginFailedException()

        // 2. 비밀번호를 비교하기 전에 시도 한 번을 센다.
        val admin = adminLoginRecorder.recordAttempt(loginId) ?: throw AdminLoginFailedException()

        // 3. 비밀번호를 확인한다.
        val password = passwordOf(command)
        if (password == null || !passwordHashPort.matches(password, admin.passwordHash)) {
            admin.lockedUntil?.let { log.warn("Admin login locked adminId={} until={}", admin.id, it) }
            throw AdminLoginFailedException()
        }

        // 4. 시도 횟수를 지운다.
        adminLoginRecorder.recordSuccess(admin)

        // 5. access token과 로그인이 끝나는 시각에 만료되는 refresh token을 발급한다.
        val accessToken = tokenPort.issueAccessToken(admin.id, TokenRole.ADMIN)
        val refreshToken = issueRefreshToken(admin)

        // 6. 비밀번호를 확인한 관리자의 버전과 함께 refresh token을 저장한다.
        adminRefreshTokenStorePort.save(
            StoredAdminRefreshToken(
                id = refreshToken.id,
                adminId = admin.id,
                loginVersion = admin.loginVersion,
                expiresAt = refreshToken.expiresAt
            )
        )
        log.info("Admin logged in adminId={}", admin.id)

        return LoginAdminResult(
            accessToken = accessToken.value,
            accessTokenExpiresAt = accessToken.expiresAt,
            refreshToken = refreshToken.value,
            refreshTokenExpiresAt = refreshToken.expiresAt
        )
    }

    private fun issueRefreshToken(admin: Admin): IssuedToken {
        val expiresAt = Instant.now(clock).plus(Admin.LOGIN_DURATION)

        return checkNotNull(tokenPort.issueRefreshToken(admin.id, expiresAt)) { "로그인이 끝나는 시각이 이미 지났습니다" }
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
