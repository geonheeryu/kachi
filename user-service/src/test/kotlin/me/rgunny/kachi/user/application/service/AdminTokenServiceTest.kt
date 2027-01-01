package me.rgunny.kachi.user.application.service

import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import me.rgunny.kachi.user.application.exception.InvalidTokenException
import me.rgunny.kachi.user.application.port.inbound.admin.model.LogoutAdminCommand
import me.rgunny.kachi.user.application.port.inbound.admin.model.RefreshAdminTokenCommand
import me.rgunny.kachi.user.application.port.inbound.admin.model.RefreshAdminTokenResult
import me.rgunny.kachi.user.application.port.outbound.auth.AdminRefreshTokenStorePort
import me.rgunny.kachi.user.application.port.outbound.auth.TokenPort
import me.rgunny.kachi.user.application.port.outbound.auth.model.StoredAdminRefreshToken
import me.rgunny.kachi.user.application.token.IssuedToken
import me.rgunny.kachi.user.application.token.TokenRole
import me.rgunny.kachi.user.domain.Admin
import me.rgunny.kachi.user.domain.AdminLoginId
import me.rgunny.kachi.user.domain.PasswordHash
import me.rgunny.kachi.user.domain.UserId
import me.rgunny.kachi.user.fake.FakeAdminPersistencePort
import me.rgunny.kachi.user.fake.FakeAdminRefreshTokenStorePort
import me.rgunny.kachi.user.fake.FakeTokenPort
import me.rgunny.kachi.user.fixture.UserTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("AdminTokenService")
class AdminTokenServiceTest {

    private val admin = Admin.create(AdminLoginId.of("kachi-ops"), PasswordHash.of("{test}password"))
    private val admins = FakeAdminPersistencePort(admin)
    private val adminTokens = FakeAdminRefreshTokenStorePort()
    private val tokenPort = FakeTokenPort()

    @Test
    @DisplayName("재발급하면 만료 시각과 버전을 이어받은 토큰으로 바꾸고 ADMIN 역할의 access token을 돌려준다")
    fun rotateToken() {
        val token = issueStoredToken()

        val refreshed = refresh(token)

        val stored = adminTokens.tokens.single()
        assertEquals("${admin.id}:${stored.id}", refreshed.refreshToken)
        assertEquals(StoredAdminRefreshToken(stored.id, admin.id, admin.loginVersion, token.expiresAt), stored)
        assertEquals("${admin.id}:ADMIN", refreshed.accessToken)
        assertFailsWith<InvalidTokenException> { refresh(token) }
    }

    @Test
    @DisplayName("식별자가 다른 관리자의 토큰은 버전이 같아도 재발급하지 않는다")
    fun rejectOtherAdmin() {
        val token = issueStoredToken(adminId = UserId.newId())
        val notRotated = object : AdminRefreshTokenStorePort by adminTokens {
            override fun rotate(oldTokenId: String, newToken: StoredAdminRefreshToken): Boolean = error("토큰을 바꾸지 않는다")
        }

        assertFailsWith<InvalidTokenException> { refresh(token, adminTokens = notRotated) }
    }

    @Test
    @DisplayName("로그인 정보의 버전이 다르면 재발급하지 않는다")
    fun rejectOtherVersion() {
        val token = issueStoredToken()
        admins.save(admin.changeLogin(admin.loginId, admin.passwordHash))

        assertFailsWith<InvalidTokenException> { refresh(token) }
    }

    @Test
    @DisplayName("발급하거나 교체하지 못하면 토큰을 돌려주지 않는다")
    fun rejectWhenNotIssuedOrRotated() {
        val token = issueStoredToken()
        val expiredBeforeIssue = object : TokenPort by tokenPort {
            override fun parseToken(token: String) = tokenPort.parseToken(token)?.copy(expiresAt = UserTestFixture.NOW)
        }
        val rotatedByOther = object : AdminRefreshTokenStorePort by adminTokens {
            override fun rotate(oldTokenId: String, newToken: StoredAdminRefreshToken): Boolean = false
        }

        assertFailsWith<InvalidTokenException> { refresh(token, tokenPort = expiredBeforeIssue) }
        assertFailsWith<InvalidTokenException> { refresh(token, adminTokens = rotatedByOther) }

        assertEquals(listOf(token.id), adminTokens.tokens.map { it.id })
    }

    @Test
    @DisplayName("access token으로는 재발급하거나 로그아웃하지 못한다")
    fun rejectAccessToken() {
        val accessToken = tokenPort.issueAccessToken(admin.id, TokenRole.ADMIN)

        assertFailsWith<InvalidTokenException> { refresh(accessToken) }
        assertFailsWith<InvalidTokenException> { service().logout(LogoutAdminCommand(accessToken.value)) }
    }

    @Test
    @DisplayName("로그아웃은 받은 토큰만 지우고, 이미 지운 토큰이어도 성공한다")
    fun revokeOnlyGivenToken() {
        val token = issueStoredToken()
        val other = issueStoredToken()

        repeat(2) { service().logout(LogoutAdminCommand(token.value)) }

        assertEquals(listOf(other.id), adminTokens.tokens.map { it.id })
    }

    @Test
    @DisplayName("요청과 결과를 문자열로 바꿔도 토큰이 드러나지 않는다")
    fun hideTokens() {
        val token = issueStoredToken().value
        val refreshed = service().refresh(RefreshAdminTokenCommand(token))

        val texts = listOf(RefreshAdminTokenCommand(token), LogoutAdminCommand(token), refreshed).map { it.toString() }

        listOf(token, refreshed.accessToken, refreshed.refreshToken).forEach { secret -> assertFalse(texts.any { secret in it }) }
    }

    private fun issueStoredToken(adminId: UserId = admin.id): IssuedToken {
        val expiresAt = UserTestFixture.NOW.plus(Duration.ofHours(1))
        val token = assertNotNull(tokenPort.issueRefreshToken(adminId, expiresAt))
        adminTokens.save(StoredAdminRefreshToken(token.id, adminId, admin.loginVersion, expiresAt))

        return token
    }

    private fun refresh(
        token: IssuedToken,
        tokenPort: TokenPort = this.tokenPort,
        adminTokens: AdminRefreshTokenStorePort = this.adminTokens
    ): RefreshAdminTokenResult {
        return service(tokenPort, adminTokens).refresh(RefreshAdminTokenCommand(token.value))
    }

    private fun service(
        tokenPort: TokenPort = this.tokenPort,
        adminTokens: AdminRefreshTokenStorePort = this.adminTokens
    ): AdminTokenService {
        return AdminTokenService(tokenPort, adminTokens, admins)
    }
}
