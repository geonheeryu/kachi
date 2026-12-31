package me.rgunny.kachi.user.application.service

import me.rgunny.kachi.user.application.exception.InvalidTokenException
import me.rgunny.kachi.user.application.port.inbound.admin.LogoutAdminUseCase
import me.rgunny.kachi.user.application.port.inbound.admin.RefreshAdminTokenUseCase
import me.rgunny.kachi.user.application.port.inbound.admin.model.LogoutAdminCommand
import me.rgunny.kachi.user.application.port.inbound.admin.model.RefreshAdminTokenCommand
import me.rgunny.kachi.user.application.port.inbound.admin.model.RefreshAdminTokenResult
import me.rgunny.kachi.user.application.port.outbound.auth.AdminPersistencePort
import me.rgunny.kachi.user.application.port.outbound.auth.AdminRefreshTokenStorePort
import me.rgunny.kachi.user.application.port.outbound.auth.TokenPort
import me.rgunny.kachi.user.application.port.outbound.auth.model.StoredAdminRefreshToken
import me.rgunny.kachi.user.application.token.ParsedToken
import me.rgunny.kachi.user.application.token.TokenRole
import me.rgunny.kachi.user.application.token.TokenType
import org.springframework.stereotype.Service

/**
 * 관리자의 토큰을 재발급하고 폐기하는 서비스.
 */
@Service
class AdminTokenService(
    private val tokenPort: TokenPort,
    private val adminRefreshTokenStorePort: AdminRefreshTokenStorePort,
    private val adminPersistencePort: AdminPersistencePort
) : RefreshAdminTokenUseCase, LogoutAdminUseCase {

    override fun refresh(command: RefreshAdminTokenCommand): RefreshAdminTokenResult {
        // 1. 서명과 만료를 확인하고 refresh token만 받는다.
        val token = parseRefreshToken(command.refreshToken)

        // 2. 저장소에 남아 있는 관리자의 토큰인지 확인한다.
        val loginVersion = adminRefreshTokenStorePort.findLoginVersion(token.userId, token.id) ?: throw InvalidTokenException()

        // 3. 토큰을 발급한 뒤 관리자의 로그인 정보가 바뀌지 않았는지 확인한다.
        val admin = adminPersistencePort.find()
        if (admin?.id != token.userId || admin.loginVersion != loginVersion) {
            throw InvalidTokenException()
        }

        // 4. 만료 시각을 이어받은 refresh token과 access token을 발급한다.
        val refreshToken = tokenPort.issueRefreshToken(admin.id, token.expiresAt) ?: throw InvalidTokenException()
        val accessToken = tokenPort.issueAccessToken(admin.id, TokenRole.ADMIN)

        // 5. 확인한 버전을 이어받은 새 토큰으로 옛 토큰을 바꾼다.
        val rotated = adminRefreshTokenStorePort.rotate(
            oldTokenId = token.id,
            newToken = StoredAdminRefreshToken(
                id = refreshToken.id,
                adminId = admin.id,
                loginVersion = loginVersion,
                expiresAt = refreshToken.expiresAt
            )
        )
        if (!rotated) {
            throw InvalidTokenException()
        }

        return RefreshAdminTokenResult(
            accessToken = accessToken.value,
            accessTokenExpiresAt = accessToken.expiresAt,
            refreshToken = refreshToken.value,
            refreshTokenExpiresAt = refreshToken.expiresAt
        )
    }

    override fun logout(command: LogoutAdminCommand) {
        val token = parseRefreshToken(command.refreshToken)

        adminRefreshTokenStorePort.revoke(token.userId, token.id)
    }

    private fun parseRefreshToken(refreshToken: String): ParsedToken {
        return tokenPort.parseToken(refreshToken)?.takeIf { it.type == TokenType.REFRESH } ?: throw InvalidTokenException()
    }
}
