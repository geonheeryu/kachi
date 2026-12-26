package me.rgunny.kachi.user.application.service

import me.rgunny.kachi.user.application.exception.InvalidTokenException
import me.rgunny.kachi.user.application.port.inbound.auth.model.IssueAuthTokensCommand
import me.rgunny.kachi.user.application.port.inbound.auth.model.IssueAuthTokensResult
import me.rgunny.kachi.user.application.port.inbound.auth.IssueAuthTokensUseCase
import me.rgunny.kachi.user.application.port.inbound.auth.model.LogoutCommand
import me.rgunny.kachi.user.application.port.inbound.auth.LogoutUseCase
import me.rgunny.kachi.user.application.port.inbound.auth.model.RefreshTokenCommand
import me.rgunny.kachi.user.application.port.inbound.auth.model.RefreshTokenResult
import me.rgunny.kachi.user.application.port.inbound.auth.RefreshTokenUseCase
import me.rgunny.kachi.user.application.port.outbound.auth.RefreshTokenStorePort
import me.rgunny.kachi.user.application.port.outbound.auth.TokenPort
import me.rgunny.kachi.user.application.token.StoredRefreshToken
import me.rgunny.kachi.user.application.token.TokenType
import org.springframework.stereotype.Service

@Service
class TokenService(
    private val tokenPort: TokenPort,
    private val refreshTokenStorePort: RefreshTokenStorePort,
    private val userLoginRecorder: UserLoginRecorder,
    private val activeUserValidator: ActiveUserValidator
) : IssueAuthTokensUseCase, RefreshTokenUseCase, LogoutUseCase {

    override fun issue(command: IssueAuthTokensCommand): IssueAuthTokensResult {
        // 1. 인증 성공 사용자가 현재도 활성 상태인지 확인하고 로그인 성공 시각을 기록한다.
        val loggedInUser = userLoginRecorder.record(command.userId)

        // 2. access token과 refresh token을 발급한다.
        val accessToken = tokenPort.issueAccessToken(loggedInUser.id, loggedInUser.role)
        val refreshToken = tokenPort.issueRefreshToken(loggedInUser.id)

        // 3. refresh token은 재발급 검증과 회전을 위해 저장소에 등록한다.
        refreshTokenStorePort.save(
            StoredRefreshToken(
                id = refreshToken.id,
                userId = loggedInUser.id,
                expiresAt = refreshToken.expiresAt
            )
        )

        return IssueAuthTokensResult(
            accessToken = accessToken.value,
            accessTokenExpiresAt = accessToken.expiresAt,
            refreshToken = refreshToken.value,
            refreshTokenExpiresAt = refreshToken.expiresAt
        )
    }

    override fun refresh(command: RefreshTokenCommand): RefreshTokenResult {
        // 1. refresh token의 서명과 만료 시간을 검증한다.
        if (!tokenPort.isValid(command.refreshToken)) {
            throw InvalidTokenException()
        }

        // 2. API 인증용 access token이 아니라 재발급용 refresh token인지 확인한다.
        val claims = tokenPort.parseToken(command.refreshToken)
        if (claims.type != TokenType.REFRESH) {
            throw InvalidTokenException("refresh token이 필요합니다")
        }

        // 3. 토큰의 사용자가 여전히 활성 상태인지 확인한다.
        val user = activeUserValidator.get(claims.userId)

        // 4. 저장소에 남아 있는 refresh token만 재발급에 사용할 수 있다.
        if (!refreshTokenStorePort.exists(user.id, claims.id)) {
            throw InvalidTokenException()
        }

        // 5. 새 토큰을 발급하고 기존 refresh token을 새 refresh token으로 회전한다.
        val accessToken = tokenPort.issueAccessToken(user.id, user.role)
        val refreshToken = tokenPort.issueRefreshToken(user.id)
        val rotated = refreshTokenStorePort.rotate(
            userId = user.id,
            oldTokenId = claims.id,
            newToken = StoredRefreshToken(
                id = refreshToken.id,
                userId = user.id,
                expiresAt = refreshToken.expiresAt
            )
        )

        if (!rotated) {
            throw InvalidTokenException()
        }

        return RefreshTokenResult(
            accessToken = accessToken.value,
            accessTokenExpiresAt = accessToken.expiresAt,
            refreshToken = refreshToken.value,
            refreshTokenExpiresAt = refreshToken.expiresAt
        )
    }

    override fun logout(command: LogoutCommand) {
        // 1. refresh token의 서명과 만료 시간을 검증한다.
        if (!tokenPort.isValid(command.refreshToken)) {
            throw InvalidTokenException()
        }

        // 2. 로그아웃은 서버가 관리하는 refresh token만 폐기한다.
        val claims = tokenPort.parseToken(command.refreshToken)
        if (claims.type != TokenType.REFRESH) {
            throw InvalidTokenException("refresh token이 필요합니다")
        }

        // 3. 이미 저장소에 없더라도 로그아웃 결과는 성공으로 본다.
        refreshTokenStorePort.revoke(claims.userId, claims.id)
    }
}
