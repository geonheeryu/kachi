package me.rgunny.kachi.user.application.service

import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import me.rgunny.kachi.user.UserServiceApplicationTestContainersConfig
import me.rgunny.kachi.user.application.exception.AdminLoginFailedException
import me.rgunny.kachi.user.application.port.inbound.admin.model.LoginAdminCommand
import me.rgunny.kachi.user.application.port.outbound.auth.AdminCredentialPersistencePort
import me.rgunny.kachi.user.application.port.outbound.auth.TokenPort
import me.rgunny.kachi.user.application.port.outbound.user.UserPersistencePort
import me.rgunny.kachi.user.config.AdminProperties
import me.rgunny.kachi.user.domain.AdminCredential
import me.rgunny.kachi.user.domain.UserRole
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.test.context.ActiveProfiles
import org.springframework.transaction.support.TransactionTemplate

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
@Import(UserServiceApplicationTestContainersConfig::class)
@DisplayName("AdminLoginService 통합 테스트")
class AdminLoginServiceIntegrationTest @Autowired constructor(
    private val adminLoginService: AdminLoginService,
    private val userPersistencePort: UserPersistencePort,
    private val adminCredentialPersistencePort: AdminCredentialPersistencePort,
    private val tokenPort: TokenPort,
    private val transactionTemplate: TransactionTemplate,
    private val adminProperties: AdminProperties
) {

    @AfterEach
    fun clearAttempts() {
        transactionTemplate.executeWithoutResult { adminCredentialPersistencePort.save(credential().succeed()) }
    }

    @Test
    @DisplayName("설정의 이메일과 비밀번호로 로그인하면 ADMIN 역할의 access token을 받는다")
    fun loginWithConfiguredPassword() {
        val result = adminLoginService.login(LoginAdminCommand(adminProperties.email, adminProperties.password))

        val token = tokenPort.parseToken(result.accessToken)
        assertEquals(admin().id, token.userId)
        assertEquals(UserRole.ADMIN, token.role)
        assertEquals(0, credential().attemptCount)
    }

    @Test
    @DisplayName("틀린 비밀번호가 한꺼번에 와도 모두 세고, 상한에 이르면 맞는 비밀번호도 거부한다")
    fun countConcurrentFailures() {
        val wrong = LoginAdminCommand(adminProperties.email, "wrong-admin-password")

        Executors.newFixedThreadPool(CONCURRENT_LOGINS).use { executor ->
            val logins = List(AdminCredential.MAX_ATTEMPTS) { Callable { runCatching { adminLoginService.login(wrong) }.exceptionOrNull() } }
            executor.invokeAll(logins).forEach { assertEquals(AdminLoginFailedException::class, it.get()?.let { failure -> failure::class }) }
        }

        assertEquals(AdminCredential.MAX_ATTEMPTS, credential().attemptCount)
        assertFailsWith<AdminLoginFailedException> {
            adminLoginService.login(LoginAdminCommand(adminProperties.email, adminProperties.password))
        }
    }

    private fun admin() = userPersistencePort.findAllByRole(UserRole.ADMIN).single()

    private fun credential(): AdminCredential {
        return assertNotNull(transactionTemplate.execute { adminCredentialPersistencePort.findByUserIdForUpdate(admin().id) })
    }

    private companion object {
        const val CONCURRENT_LOGINS = 5
    }
}
