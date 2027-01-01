package me.rgunny.kachi.user.application.service

import me.rgunny.kachi.user.application.exception.InactiveUserException
import me.rgunny.kachi.user.application.exception.InvalidTokenException
import me.rgunny.kachi.user.application.port.inbound.auth.model.IssueAuthTokensCommand
import me.rgunny.kachi.user.application.port.inbound.auth.model.IssueAuthTokensResult
import me.rgunny.kachi.user.application.port.inbound.auth.model.LogoutCommand
import me.rgunny.kachi.user.application.port.inbound.auth.model.RefreshTokenCommand
import me.rgunny.kachi.user.application.port.inbound.auth.model.RefreshTokenResult
import me.rgunny.kachi.user.application.port.outbound.auth.RefreshTokenStorePort
import me.rgunny.kachi.user.application.port.outbound.auth.TokenPort
import me.rgunny.kachi.user.application.port.outbound.user.UserPersistencePort
import me.rgunny.kachi.user.application.token.IssuedToken
import me.rgunny.kachi.user.application.token.ParsedToken
import me.rgunny.kachi.user.application.token.StoredRefreshToken
import me.rgunny.kachi.user.application.token.TokenRole
import me.rgunny.kachi.user.application.token.TokenType
import me.rgunny.kachi.user.domain.AuthProvider
import me.rgunny.kachi.user.domain.Email
import me.rgunny.kachi.user.domain.Nickname
import me.rgunny.kachi.user.domain.ProviderUserId
import me.rgunny.kachi.user.domain.User
import me.rgunny.kachi.user.domain.UserId
import me.rgunny.kachi.user.domain.UserStatus
import me.rgunny.kachi.user.fixture.UserTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@DisplayName("TokenService")
class TokenServiceTest {
    private val userId = UserId.newId()
    private val registeredAt = UserTestFixture.NOW
    private val loggedInAt = UserTestFixture.NOW.plus(Duration.ofHours(1))
    private val clock = Clock.fixed(loggedInAt, ZoneOffset.UTC)

    @Nested
    @DisplayName("issue()")
    inner class Issue {

        @Test
        @DisplayName("활성 사용자에게 access token과 refresh token을 발급하고 refresh token을 저장한다")
        fun issueAuthTokens() {
            val tokenPort = FakeTokenPort()
            val service = tokenService(tokenPort = tokenPort)

            val result = service.issue(IssueAuthTokensCommand(userId))

            assertEquals(userId, tokenPort.issuedAccessTokenUserId)
            assertEquals(TokenRole.USER, tokenPort.issuedAccessTokenRole)
            assertEquals(userId, tokenPort.issuedRefreshTokenUserId)
            assertEquals(loggedInAt, service.userPersistencePort.savedUser?.lastLoginAt)
            assertEquals("new-refresh-token-id", service.refreshTokenStorePort.savedToken?.id)
            assertEquals(userId, service.refreshTokenStorePort.savedToken?.userId)
            assertEquals("new-access-token", result.accessToken)
            assertEquals("new-refresh-token", result.refreshToken)
        }

        @Test
        @DisplayName("활성 사용자가 아니면 토큰을 발급하지 않는다")
        fun rejectInactiveUser() {
            val tokenPort = FakeTokenPort()
            val service = tokenService(
                tokenPort = tokenPort,
                users = mapOf(userId to user(status = UserStatus.DELETED))
            )

            assertFailsWith<InactiveUserException> {
                service.issue(IssueAuthTokensCommand(userId))
            }

            assertEquals(null, tokenPort.issuedAccessTokenUserId)
            assertEquals(null, tokenPort.issuedRefreshTokenUserId)
            assertEquals(null, service.refreshTokenStorePort.savedToken)
        }
    }

    @Nested
    @DisplayName("refresh()")
    inner class Refresh {

        @Test
        @DisplayName("refresh token으로 access token과 refresh token을 갱신한다")
        fun refreshToken() {
            val tokenPort = FakeTokenPort()
            val service = tokenService(tokenPort = tokenPort)

            val result = service.refresh(RefreshTokenCommand(refreshToken = "valid-refresh-token"))

            assertEquals("valid-refresh-token", tokenPort.parsedToken)
            assertEquals(userId to "refresh-token-id", service.refreshTokenStorePort.checkedToken)
            assertEquals(userId, tokenPort.issuedAccessTokenUserId)
            assertEquals(TokenRole.USER, tokenPort.issuedAccessTokenRole)
            assertEquals(userId, tokenPort.issuedRefreshTokenUserId)
            assertEquals("refresh-token-id", service.refreshTokenStorePort.rotatedOldTokenId)
            assertEquals("new-refresh-token-id", service.refreshTokenStorePort.rotatedNewToken?.id)
            assertEquals("new-access-token", result.accessToken)
            assertEquals("new-refresh-token", result.refreshToken)
        }

        @Test
        @DisplayName("유효하지 않은 토큰이면 실패한다")
        fun rejectInvalidToken() {
            val tokenPort = FakeTokenPort(valid = false)
            val service = tokenService(tokenPort = tokenPort)

            assertFailsWith<InvalidTokenException> {
                service.refresh(RefreshTokenCommand(refreshToken = "invalid-token"))
            }

            assertEquals(null, service.refreshTokenStorePort.checkedToken)
        }

        @Test
        @DisplayName("저장소에 없는 refresh token이면 실패한다")
        fun rejectMissingStoredRefreshToken() {
            val tokenPort = FakeTokenPort()
            val service = tokenService(
                tokenPort = tokenPort,
                refreshTokenStorePort = FakeRefreshTokenStorePort(exists = false)
            )

            assertFailsWith<InvalidTokenException> {
                service.refresh(RefreshTokenCommand(refreshToken = "missing-refresh-token"))
            }

            assertEquals(null, tokenPort.issuedAccessTokenUserId)
            assertEquals(null, tokenPort.issuedRefreshTokenUserId)
        }

        @Test
        @DisplayName("refresh token 회전에 실패하면 실패한다")
        fun rejectFailedRefreshTokenRotation() {
            val service = tokenService(
                tokenPort = FakeTokenPort(),
                refreshTokenStorePort = FakeRefreshTokenStorePort(rotate = false)
            )

            assertFailsWith<InvalidTokenException> {
                service.refresh(RefreshTokenCommand(refreshToken = "valid-refresh-token"))
            }
        }

        @Test
        @DisplayName("refresh token이 아니면 실패한다")
        fun rejectNonRefreshToken() {
            val tokenPort = FakeTokenPort(tokenType = TokenType.ACCESS)
            val service = tokenService(tokenPort = tokenPort)

            assertFailsWith<InvalidTokenException> {
                service.refresh(RefreshTokenCommand(refreshToken = "access-token"))
            }
        }

        @Test
        @DisplayName("활성 사용자가 아니면 실패한다")
        fun rejectInactiveUser() {
            val tokenPort = FakeTokenPort()
            val service = tokenService(
                tokenPort = tokenPort,
                users = mapOf(userId to user(status = UserStatus.DELETED))
            )

            assertFailsWith<InactiveUserException> {
                service.refresh(RefreshTokenCommand(refreshToken = "valid-refresh-token"))
            }
        }
    }

    @Nested
    @DisplayName("logout()")
    inner class Logout {

        @Test
        @DisplayName("refresh token을 폐기한다")
        fun logout() {
            val tokenPort = FakeTokenPort()
            val service = tokenService(tokenPort = tokenPort)

            service.logout(LogoutCommand(refreshToken = "valid-refresh-token"))

            assertEquals("valid-refresh-token", tokenPort.parsedToken)
            assertEquals(userId to "refresh-token-id", service.refreshTokenStorePort.revokedToken)
        }

        @Test
        @DisplayName("유효하지 않은 토큰이면 실패한다")
        fun rejectInvalidToken() {
            val tokenPort = FakeTokenPort(valid = false)
            val service = tokenService(tokenPort = tokenPort)

            assertFailsWith<InvalidTokenException> {
                service.logout(LogoutCommand(refreshToken = "invalid-token"))
            }

            assertEquals(null, service.refreshTokenStorePort.revokedToken)
        }

        @Test
        @DisplayName("refresh token이 아니면 실패한다")
        fun rejectNonRefreshToken() {
            val tokenPort = FakeTokenPort(tokenType = TokenType.ACCESS)
            val service = tokenService(tokenPort = tokenPort)

            assertFailsWith<InvalidTokenException> {
                service.logout(LogoutCommand(refreshToken = "access-token"))
            }

            assertEquals(null, service.refreshTokenStorePort.revokedToken)
        }
    }

    private fun tokenService(
        tokenPort: TokenPort,
        refreshTokenStorePort: FakeRefreshTokenStorePort = FakeRefreshTokenStorePort(),
        users: Map<UserId, User> = mapOf(userId to user())
    ): TokenServiceFixture {
        val userPersistencePort = FakeUserPersistencePort(users)
        val activeUserValidator = ActiveUserValidator(userPersistencePort)

        val tokenService = TokenService(
            tokenPort = tokenPort,
            refreshTokenStorePort = refreshTokenStorePort,
            userLoginRecorder = UserLoginRecorder(activeUserValidator, userPersistencePort, clock),
            activeUserValidator = activeUserValidator
        )

        return TokenServiceFixture(
            tokenService = tokenService,
            refreshTokenStorePort = refreshTokenStorePort,
            userPersistencePort = userPersistencePort
        )
    }

    private data class TokenServiceFixture(
        val tokenService: TokenService,
        val refreshTokenStorePort: FakeRefreshTokenStorePort,
        val userPersistencePort: FakeUserPersistencePort
    ) {
        fun issue(command: IssueAuthTokensCommand): IssueAuthTokensResult {
            return tokenService.issue(command)
        }

        fun refresh(command: RefreshTokenCommand): RefreshTokenResult {
            return tokenService.refresh(command)
        }

        fun logout(command: LogoutCommand) {
            tokenService.logout(command)
        }
    }

    private inner class FakeTokenPort(
        private val valid: Boolean = true,
        private val tokenType: TokenType = TokenType.REFRESH
    ) : TokenPort {
        var parsedToken: String? = null
        var issuedAccessTokenUserId: UserId? = null
        var issuedAccessTokenRole: TokenRole? = null
        var issuedRefreshTokenUserId: UserId? = null

        override fun issueAccessToken(userId: UserId, role: TokenRole): IssuedToken {
            issuedAccessTokenUserId = userId
            issuedAccessTokenRole = role

            return IssuedToken(
                id = "new-access-token-id",
                value = "new-access-token",
                expiresAt = UserTestFixture.NOW.plus(Duration.ofMinutes(15))
            )
        }

        override fun issueRefreshToken(userId: UserId): IssuedToken {
            issuedRefreshTokenUserId = userId

            return IssuedToken(
                id = "new-refresh-token-id",
                value = "new-refresh-token",
                expiresAt = UserTestFixture.NOW.plus(Duration.ofDays(14))
            )
        }

        override fun issueRefreshToken(userId: UserId, expiresAt: Instant): IssuedToken? {
            throw UnsupportedOperationException("사용자의 토큰은 만료 시각을 정해 발급하지 않는다")
        }

        override fun parseToken(token: String): ParsedToken? {
            parsedToken = token
            if (!valid) {
                return null
            }

            return ParsedToken(
                id = "refresh-token-id",
                userId = userId,
                type = tokenType,
                role = null,
                expiresAt = UserTestFixture.NOW.plus(Duration.ofDays(14))
            )
        }
    }

    private class FakeRefreshTokenStorePort(
        private val exists: Boolean = true,
        private val rotate: Boolean = true
    ) : RefreshTokenStorePort {
        var checkedToken: Pair<UserId, String>? = null
        var savedToken: StoredRefreshToken? = null
        var rotatedOldTokenId: String? = null
        var rotatedNewToken: StoredRefreshToken? = null
        var revokedToken: Pair<UserId, String>? = null

        override fun save(token: StoredRefreshToken) {
            savedToken = token
        }

        override fun exists(userId: UserId, tokenId: String): Boolean {
            checkedToken = userId to tokenId

            return exists
        }

        override fun rotate(userId: UserId, oldTokenId: String, newToken: StoredRefreshToken): Boolean {
            rotatedOldTokenId = oldTokenId
            rotatedNewToken = newToken

            return rotate
        }

        override fun revoke(userId: UserId, tokenId: String) {
            revokedToken = userId to tokenId
        }
    }

    private class FakeUserPersistencePort(
        private val users: Map<UserId, User>
    ) : UserPersistencePort {
        var savedUser: User? = null

        override fun findById(userId: UserId): User? {
            return users[userId]
        }

        override fun findByIdForUpdate(userId: UserId): User? = findById(userId)

        override fun findByAuthProviderAndProviderUserId(
            authProvider: AuthProvider,
            providerUserId: ProviderUserId
        ): User? {
            return null
        }

        override fun findByEmail(email: Email): User? = null

        override fun existsByEmail(email: Email): Boolean {
            return false
        }


        override fun save(user: User): User {
            savedUser = user

            return user
        }

        override fun deleteById(userId: UserId) = Unit
    }

    private fun user(status: UserStatus = UserStatus.ACTIVE): User {
        return User.restore(
            id = userId,
            email = Email.of("rgunny@kachi.com"),
            nickname = Nickname.of("rgunny"),
            status = status,
            authProvider = AuthProvider.GOOGLE,
            providerUserId = ProviderUserId.of("google-123"),
            registeredAt = registeredAt,
            lastLoginAt = null,
            deactivatedAt = null
        )
    }
}
