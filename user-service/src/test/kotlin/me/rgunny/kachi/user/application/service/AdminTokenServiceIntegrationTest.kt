package me.rgunny.kachi.user.application.service

import java.time.Clock
import java.time.Duration
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import me.rgunny.kachi.user.UserServiceApplicationTestContainersConfig
import me.rgunny.kachi.user.adapter.outbound.auth.JwtKeySet
import me.rgunny.kachi.user.application.exception.InvalidTokenException
import me.rgunny.kachi.user.application.exception.UserNotFoundException
import me.rgunny.kachi.user.application.port.inbound.admin.model.LoginAdminCommand
import me.rgunny.kachi.user.application.port.inbound.admin.model.LoginAdminResult
import me.rgunny.kachi.user.application.port.inbound.admin.model.LogoutAdminCommand
import me.rgunny.kachi.user.application.port.inbound.admin.model.RefreshAdminTokenCommand
import me.rgunny.kachi.user.application.port.inbound.admin.model.RefreshAdminTokenResult
import me.rgunny.kachi.user.application.port.inbound.admin.model.SyncAdminAccountCommand
import me.rgunny.kachi.user.application.port.inbound.auth.model.IssueAuthTokensCommand
import me.rgunny.kachi.user.application.port.inbound.auth.model.LogoutCommand
import me.rgunny.kachi.user.application.port.inbound.auth.model.RefreshTokenCommand
import me.rgunny.kachi.user.application.port.outbound.auth.AdminPersistencePort
import me.rgunny.kachi.user.application.port.outbound.auth.AdminRefreshTokenStorePort
import me.rgunny.kachi.user.application.port.outbound.auth.PasswordHashPort
import me.rgunny.kachi.user.application.port.outbound.auth.RefreshTokenStorePort
import me.rgunny.kachi.user.application.port.outbound.auth.TokenPort
import me.rgunny.kachi.user.application.port.outbound.auth.model.StoredAdminRefreshToken
import me.rgunny.kachi.user.application.port.outbound.user.UserPersistencePort
import me.rgunny.kachi.user.application.token.IssuedToken
import me.rgunny.kachi.user.application.token.ParsedToken
import me.rgunny.kachi.user.application.token.TokenRole
import me.rgunny.kachi.user.config.AdminProperties
import me.rgunny.kachi.user.config.JwtConfig
import me.rgunny.kachi.user.config.JwtProperties
import me.rgunny.kachi.user.domain.Admin
import me.rgunny.kachi.user.domain.AdminLoginId
import me.rgunny.kachi.user.domain.AdminPassword
import me.rgunny.kachi.user.domain.UserId
import me.rgunny.kachi.user.fixture.UserTestFixture
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.bean.override.convention.TestBean
import org.springframework.transaction.support.TransactionTemplate

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
@Import(UserServiceApplicationTestContainersConfig::class)
@DisplayName("AdminTokenService 통합 테스트")
class AdminTokenServiceIntegrationTest @Autowired constructor(
    private val adminTokenService: AdminTokenService,
    private val adminLoginService: AdminLoginService,
    private val adminLoginRecorder: AdminLoginRecorder,
    private val adminAccountService: AdminAccountService,
    private val userTokenService: TokenService,
    private val tokenPort: TokenPort,
    private val adminTokens: AdminRefreshTokenStorePort,
    private val userTokens: RefreshTokenStorePort,
    private val admins: AdminPersistencePort,
    private val users: UserPersistencePort,
    private val passwordHashPort: PasswordHashPort,
    private val transactionTemplate: TransactionTemplate,
    private val jwtKeySet: JwtKeySet,
    private val jwtProperties: JwtProperties,
    adminProperties: AdminProperties
) {

    private val loginId = AdminLoginId.of(adminProperties.loginId)
    private val password = AdminPassword.of(adminProperties.password)
    private val loginCommand = LoginAdminCommand(adminProperties.loginId, adminProperties.password)

    @TestBean(methodName = "fixedClock")
    private lateinit var clock: Clock

    @AfterEach
    fun restoreConfiguredAdmin() {
        changePassword(password)
        save(admin().succeed())
    }

    @Test
    @DisplayName("재발급한 refresh token도 처음 로그인한 지 12시간에 만료된다")
    fun keepLoginEndWhenRefreshed() {
        val login = login()
        val loginEnd = UserTestFixture.NOW.plus(Duration.ofHours(12))
        assertEquals(loginEnd, parse(login.refreshToken).expiresAt)

        val refreshed = refresh(login.refreshToken, after = Duration.ofHours(3))

        assertEquals(loginEnd, parse(refreshed.refreshToken).expiresAt)
        assertEquals(loginEnd, refreshed.refreshTokenExpiresAt)
        assertEquals(TokenRole.ADMIN, parse(refreshed.accessToken).role)
        assertEquals(admin().id, parse(refreshed.accessToken).userId)
        assertFalse(isStored(login.refreshToken))
        assertTrue(isStored(refreshed.refreshToken))
    }

    @Test
    @DisplayName("로그인한 지 12시간이 지난 토큰은 재발급하지 않는다")
    fun rejectAfterLoginEnd() {
        val login = login()

        assertFailsWith<InvalidTokenException> { refresh(login.refreshToken, after = Duration.ofHours(12)) }

        assertNotNull(refresh(login.refreshToken, after = Duration.ofHours(12).minusSeconds(1)))
    }

    @Test
    @DisplayName("비밀번호를 바꿨다가 되돌려도 그 전의 토큰은 재발급하지 않는다")
    fun rejectTokenBeforePasswordChange() {
        val login = login()
        changePassword(CHANGED_PASSWORD)
        assertFailsWith<InvalidTokenException> { refresh(login.refreshToken) }

        changePassword(password)

        assertFailsWith<InvalidTokenException> { refresh(login.refreshToken) }
        assertNotNull(refresh(login().refreshToken))
    }

    @Test
    @DisplayName("식별자가 다른 관리자의 토큰은 버전이 같아도 재발급하지 않는다")
    fun rejectOtherAdmin() {
        val token = issueStoredToken(UserId.newId(), admin().loginVersion)
        val notRotated = object : AdminRefreshTokenStorePort by adminTokens {
            override fun rotate(oldTokenId: String, newToken: StoredAdminRefreshToken): Boolean = error("토큰을 바꾸지 않는다")
        }

        assertFailsWith<InvalidTokenException> {
            AdminTokenService(tokenPort, notRotated, admins).refresh(RefreshAdminTokenCommand(token.value))
        }
    }

    @Test
    @DisplayName("로그인은 비밀번호를 확인한 관리자의 버전을 저장한다")
    fun saveVerifiedVersion() {
        val verifiedVersion = admin().loginVersion
        val changeBeforeIssue = object : TokenPort by tokenPort {
            override fun issueAccessToken(userId: UserId, role: TokenRole): IssuedToken {
                changePassword(CHANGED_PASSWORD)
                return tokenPort.issueAccessToken(userId, role)
            }
        }

        val login = AdminLoginService(adminLoginRecorder, passwordHashPort, changeBeforeIssue, adminTokens, clock)
            .login(loginCommand)

        assertNotEquals(verifiedVersion, admin().loginVersion)
        assertEquals(verifiedVersion, storedVersion(login.refreshToken))
        assertFailsWith<InvalidTokenException> { refresh(login.refreshToken) }
    }

    @Test
    @DisplayName("확인하는 동안 비밀번호가 바뀌면 재발급한 토큰에 옛 버전을 저장한다")
    fun keepVerifiedVersionWhenRefreshed() {
        val login = login()
        val verifiedVersion = admin().loginVersion
        val changeAfterFind = object : AdminPersistencePort by admins {
            override fun find(): Admin? = admins.find().also { changePassword(CHANGED_PASSWORD) }
        }

        val refreshed = AdminTokenService(tokenPort, adminTokens, changeAfterFind)
            .refresh(RefreshAdminTokenCommand(login.refreshToken))

        assertNotEquals(verifiedVersion, admin().loginVersion)
        assertEquals(verifiedVersion, storedVersion(refreshed.refreshToken))
        assertFailsWith<InvalidTokenException> { refresh(refreshed.refreshToken) }
    }

    @Test
    @DisplayName("발급하거나 교체하지 못하면 토큰을 돌려주지 않는다")
    fun rejectWhenNotIssuedOrRotated() {
        val login = login()
        val expiredBeforeIssue = object : TokenPort by tokenPort {
            override fun parseToken(token: String): ParsedToken? = tokenPort.parseToken(token)?.copy(expiresAt = UserTestFixture.NOW)
        }
        val rotatedByOther = object : AdminRefreshTokenStorePort by adminTokens {
            override fun rotate(oldTokenId: String, newToken: StoredAdminRefreshToken): Boolean {
                adminTokens.revoke(newToken.adminId, oldTokenId)
                return adminTokens.rotate(oldTokenId, newToken)
            }
        }

        assertFailsWith<InvalidTokenException> {
            AdminTokenService(expiredBeforeIssue, adminTokens, admins).refresh(RefreshAdminTokenCommand(login.refreshToken))
        }
        assertTrue(isStored(login.refreshToken))
        assertFailsWith<InvalidTokenException> {
            AdminTokenService(tokenPort, rotatedByOther, admins).refresh(RefreshAdminTokenCommand(login.refreshToken))
        }
    }

    @Test
    @DisplayName("같은 토큰으로 겹친 재발급은 하나만 성공한다")
    fun refreshConcurrently() {
        val login = login()

        val results = Executors.newFixedThreadPool(CONCURRENT_REFRESHES).use { executor ->
            executor.invokeAll(List(CONCURRENT_REFRESHES) { Callable { runCatching { refresh(login.refreshToken) } } }).map { it.get() }
        }

        assertEquals(1, results.count { it.isSuccess })
        assertTrue(results.mapNotNull { it.exceptionOrNull() }.all { it is InvalidTokenException })
        assertTrue(isStored(results.first { it.isSuccess }.getOrThrow().refreshToken))
    }

    @Test
    @DisplayName("로그아웃한 토큰은 재발급하지 않는다")
    fun rejectLoggedOutToken() {
        val login = login()

        adminTokenService.logout(LogoutAdminCommand(login.refreshToken))
        adminTokenService.logout(LogoutAdminCommand(login.refreshToken))

        assertFalse(isStored(login.refreshToken))
        assertFailsWith<InvalidTokenException> { refresh(login.refreshToken) }
    }

    @Test
    @DisplayName("로그인을 거부하는 동안에도 재발급한다")
    fun refreshWhileLoginLocked() {
        val login = login()
        save((1..Admin.MAX_ATTEMPTS).fold(admin()) { attempted, _ -> attempted.attempt(UserTestFixture.NOW) })

        assertNotNull(refresh(login.refreshToken))
    }

    @Test
    @DisplayName("access token으로는 재발급하거나 로그아웃하지 못한다")
    fun rejectAccessToken() {
        val login = login()

        assertFailsWith<InvalidTokenException> { refresh(login.accessToken) }
        assertFailsWith<InvalidTokenException> { adminTokenService.logout(LogoutAdminCommand(login.accessToken)) }
    }

    @Test
    @DisplayName("사용자의 refresh token으로 관리자의 토큰을 재발급하거나 지우지 못한다")
    fun separateUserTokenFromAdmin() {
        val user = users.save(UserTestFixture.user())
        val userToken = userTokenService.issue(IssueAuthTokensCommand(user.id)).refreshToken

        assertFailsWith<InvalidTokenException> { refresh(userToken) }
        adminTokenService.logout(LogoutAdminCommand(userToken))

        assertTrue(userTokens.exists(user.id, parse(userToken).id))
    }

    @Test
    @DisplayName("관리자의 refresh token으로 사용자의 토큰을 재발급하거나 지우지 못한다")
    fun separateAdminTokenFromUser() {
        val adminToken = login().refreshToken

        assertFailsWith<UserNotFoundException> { userTokenService.refresh(RefreshTokenCommand(adminToken)) }
        userTokenService.logout(LogoutCommand(adminToken))

        assertTrue(isStored(adminToken))
    }

    @Test
    @DisplayName("요청과 결과를 문자열로 바꿔도 토큰이 드러나지 않는다")
    fun hideTokens() {
        val token = login().refreshToken
        val refreshed = refresh(token)

        val texts = listOf(RefreshAdminTokenCommand(token), LogoutAdminCommand(token), refreshed).map { it.toString() }

        listOf(token, refreshed.accessToken, refreshed.refreshToken).forEach { secret -> assertFalse(texts.any { secret in it }) }
    }

    private fun login(): LoginAdminResult = adminLoginService.login(loginCommand)

    private fun refresh(refreshToken: String, after: Duration = Duration.ZERO): RefreshAdminTokenResult {
        val tokenPortAfter = JwtConfig().jwtTokenProvider(jwtKeySet, jwtProperties, UserTestFixture.clockAfter(after))

        return AdminTokenService(tokenPortAfter, adminTokens, admins).refresh(RefreshAdminTokenCommand(refreshToken))
    }

    private fun issueStoredToken(adminId: UserId, loginVersion: Int): IssuedToken {
        val token = assertNotNull(tokenPort.issueRefreshToken(adminId, UserTestFixture.NOW.plus(Admin.LOGIN_DURATION)))
        adminTokens.save(StoredAdminRefreshToken(token.id, adminId, loginVersion, token.expiresAt))

        return token
    }

    private fun changePassword(password: AdminPassword) {
        adminAccountService.sync(SyncAdminAccountCommand(loginId, password))
    }

    private fun save(admin: Admin) = transactionTemplate.executeWithoutResult { admins.save(admin) }

    private fun admin(): Admin = assertNotNull(transactionTemplate.execute { admins.findForUpdate() })

    private fun parse(token: String): ParsedToken = assertNotNull(tokenPort.parseToken(token))

    private fun isStored(refreshToken: String): Boolean = storedVersion(refreshToken) != null

    private fun storedVersion(refreshToken: String): Int? = parse(refreshToken).let { adminTokens.findLoginVersion(it.userId, it.id) }

    companion object {
        private const val CONCURRENT_REFRESHES = 5
        private val CHANGED_PASSWORD = AdminPassword.of("changed-admin-password")

        @JvmStatic
        fun fixedClock(): Clock = UserTestFixture.CLOCK
    }
}
