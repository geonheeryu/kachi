package me.rgunny.kachi.user.application.service

import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import me.rgunny.kachi.user.UserServiceApplicationTestContainersConfig
import me.rgunny.kachi.user.adapter.outbound.persistence.auth.AdminJpaRepository
import me.rgunny.kachi.user.application.port.inbound.admin.model.SyncAdminAccountCommand
import me.rgunny.kachi.user.application.port.outbound.auth.AdminPersistencePort
import me.rgunny.kachi.user.application.port.outbound.auth.PasswordHashPort
import me.rgunny.kachi.user.config.AdminProperties
import me.rgunny.kachi.user.domain.Admin
import me.rgunny.kachi.user.domain.AdminLoginId
import me.rgunny.kachi.user.domain.AdminPassword
import me.rgunny.kachi.user.fixture.UserTestFixture
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.ApplicationRunner
import org.springframework.boot.DefaultApplicationArguments
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.test.context.ActiveProfiles
import org.springframework.transaction.support.TransactionTemplate

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ActiveProfiles("test")
@Import(UserServiceApplicationTestContainersConfig::class)
@DisplayName("AdminAccountService 통합 테스트")
class AdminAccountServiceIntegrationTest @Autowired constructor(
    private val adminAccountService: AdminAccountService,
    private val adminPersistencePort: AdminPersistencePort,
    private val adminJpaRepository: AdminJpaRepository,
    private val passwordHashPort: PasswordHashPort,
    private val transactionTemplate: TransactionTemplate,
    @param:Qualifier("adminAccountInitializer") private val adminAccountInitializer: ApplicationRunner,
    adminProperties: AdminProperties
) {

    private val configuredLoginId = AdminLoginId.of(adminProperties.loginId)
    private val configuredPassword = AdminPassword.of(adminProperties.password)

    @AfterEach
    fun restoreConfiguredAdmin() {
        sync(configuredLoginId, configuredPassword)
    }

    @Test
    @DisplayName("기동하면 설정의 로그인 아이디와 비밀번호를 가진 관리자가 있다")
    fun createConfiguredAdminOnStartup() {
        assertEquals(configuredLoginId, admin().loginId)
        assertEquals(true, passwordHashPort.matches(configuredPassword, admin().passwordHash))
    }

    @Test
    @DisplayName("설정이 같으면 해시를 새로 만들지 않는다")
    fun keepHashWhenSettingsAreSame() {
        val before = admin()

        sync(configuredLoginId, configuredPassword)

        assertEquals(before.passwordHash.value, admin().passwordHash.value)
    }

    @Test
    @DisplayName("로그인 아이디와 비밀번호를 바꾸면 식별자를 유지하고 로그인 거부를 푼다")
    fun changeLogin() {
        val before = admin()
        val locked = (1..Admin.MAX_ATTEMPTS).fold(before) { admin, _ -> admin.attempt(UserTestFixture.NOW) }
        transactionTemplate.executeWithoutResult { adminPersistencePort.save(locked) }
        val loginId = AdminLoginId.of("changed-admin")
        val password = AdminPassword.of("changed-admin-password")

        sync(loginId, password)

        val changed = admin()
        assertEquals(before.id, changed.id)
        assertEquals(loginId, changed.loginId)
        assertEquals(true, passwordHashPort.matches(password, changed.passwordHash))
        assertEquals(0, changed.attemptCount)
        assertNull(changed.lockedUntil)
    }

    @Test
    @DisplayName("관리자가 없을 때 인스턴스 둘이 함께 떠도 모두 성공하고 관리자는 하나다")
    fun createConcurrently() {
        val before = admin()
        adminJpaRepository.deleteAll()

        startTwoInstances()

        assertEquals(1, adminJpaRepository.count())
        assertNotEquals(before.id, admin().id)
        assertEquals(configuredLoginId, admin().loginId)
        assertEquals(true, passwordHashPort.matches(configuredPassword, admin().passwordHash))
    }

    @Test
    @DisplayName("서로 다른 설정으로 함께 바꿔도 버전이 두 번 오른다")
    fun raiseVersionForEachConcurrentChange() {
        val before = admin()

        Executors.newFixedThreadPool(2).use { executor ->
            executor.invokeAll(List(2) { index ->
                Callable { sync(AdminLoginId.of("changed-admin-$index"), AdminPassword.of("changed-admin-password-$index")) }
            }).forEach { it.get() }
        }

        assertEquals(before.loginVersion + 2, admin().loginVersion)
    }

    private fun sync(loginId: AdminLoginId, password: AdminPassword) {
        adminAccountService.sync(SyncAdminAccountCommand(loginId, password))
    }

    private fun startTwoInstances() {
        Executors.newFixedThreadPool(2).use { executor ->
            executor.invokeAll(List(2) { Callable { adminAccountInitializer.run(DefaultApplicationArguments()) } })
                .forEach { it.get() }
        }
    }

    private fun admin(): Admin {
        return assertNotNull(transactionTemplate.execute { adminPersistencePort.findForUpdate() })
    }
}
