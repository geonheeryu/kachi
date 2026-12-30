package me.rgunny.kachi.user.application.service

import java.time.Clock
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import me.rgunny.kachi.user.UserServiceApplicationTestContainersConfig
import me.rgunny.kachi.user.application.exception.AdminLoginFailedException
import me.rgunny.kachi.user.application.port.inbound.admin.model.LoginAdminCommand
import me.rgunny.kachi.user.application.port.outbound.auth.AdminPersistencePort
import me.rgunny.kachi.user.application.port.outbound.auth.TokenPort
import me.rgunny.kachi.user.application.token.TokenRole
import me.rgunny.kachi.user.config.AdminProperties
import me.rgunny.kachi.user.domain.Admin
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
@DisplayName("AdminLoginService 통합 테스트")
class AdminLoginServiceIntegrationTest @Autowired constructor(
    private val adminLoginService: AdminLoginService,
    private val adminPersistencePort: AdminPersistencePort,
    private val tokenPort: TokenPort,
    private val transactionTemplate: TransactionTemplate,
    private val adminProperties: AdminProperties
) {

    @TestBean(methodName = "fixedClock")
    private lateinit var clock: Clock

    @AfterEach
    fun clearAttempts() {
        transactionTemplate.executeWithoutResult { adminPersistencePort.save(admin().succeed()) }
    }

    @Test
    @DisplayName("설정의 로그인 아이디와 비밀번호로 로그인하면 ADMIN 역할의 access token을 받는다")
    fun loginWithConfiguredPassword() {
        val result = adminLoginService.login(LoginAdminCommand(adminProperties.loginId, adminProperties.password))

        val token = tokenPort.parseToken(result.accessToken)!!
        assertEquals(admin().id, token.userId)
        assertEquals(TokenRole.ADMIN, token.role)
        assertEquals(0, admin().attemptCount)
    }

    @Test
    @DisplayName("틀린 비밀번호가 한꺼번에 와도 모두 세고, 상한에 이르면 맞는 비밀번호도 거부한다")
    fun countConcurrentFailures() {
        val wrong = LoginAdminCommand(adminProperties.loginId, "wrong-admin-password")

        Executors.newFixedThreadPool(CONCURRENT_LOGINS).use { executor ->
            val logins = List(Admin.MAX_ATTEMPTS) { Callable { runCatching { adminLoginService.login(wrong) }.exceptionOrNull() } }
            executor.invokeAll(logins).forEach { assertEquals(AdminLoginFailedException::class, it.get()?.let { failure -> failure::class }) }
        }

        assertEquals(Admin.MAX_ATTEMPTS, admin().attemptCount)
        assertFailsWith<AdminLoginFailedException> {
            adminLoginService.login(LoginAdminCommand(adminProperties.loginId, adminProperties.password))
        }
    }

    private fun admin(): Admin {
        return assertNotNull(transactionTemplate.execute { adminPersistencePort.findForUpdate() })
    }

    companion object {
        private const val CONCURRENT_LOGINS = 5

        @JvmStatic
        fun fixedClock(): Clock = UserTestFixture.CLOCK
    }
}
