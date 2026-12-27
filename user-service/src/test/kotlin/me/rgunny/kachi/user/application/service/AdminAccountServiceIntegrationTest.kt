package me.rgunny.kachi.user.application.service

import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import me.rgunny.kachi.user.UserServiceApplicationTestContainersConfig
import me.rgunny.kachi.user.adapter.outbound.persistence.withdrawal.WithdrawnUserJpaRepository
import me.rgunny.kachi.user.application.exception.AdminEmailInUseException
import me.rgunny.kachi.user.application.port.inbound.admin.model.SyncAdminAccountCommand
import me.rgunny.kachi.user.application.port.outbound.auth.AdminCredentialPersistencePort
import me.rgunny.kachi.user.application.port.outbound.auth.PasswordHashPort
import me.rgunny.kachi.user.application.port.outbound.binding.ChannelBindingPersistencePort
import me.rgunny.kachi.user.application.port.outbound.user.UserPersistencePort
import me.rgunny.kachi.user.config.AdminProperties
import me.rgunny.kachi.user.domain.AdminCredential
import me.rgunny.kachi.user.domain.AdminPassword
import me.rgunny.kachi.user.domain.AuthProvider
import me.rgunny.kachi.user.domain.Email
import me.rgunny.kachi.user.domain.Nickname
import me.rgunny.kachi.user.domain.SubscriptionChannel
import me.rgunny.kachi.user.domain.User
import me.rgunny.kachi.user.domain.UserId
import me.rgunny.kachi.user.domain.UserRole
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
    private val userPersistencePort: UserPersistencePort,
    private val adminCredentialPersistencePort: AdminCredentialPersistencePort,
    private val channelBindingPersistencePort: ChannelBindingPersistencePort,
    private val withdrawnUserJpaRepository: WithdrawnUserJpaRepository,
    private val passwordHashPort: PasswordHashPort,
    private val transactionTemplate: TransactionTemplate,
    @param:Qualifier("adminAccountInitializer") private val adminAccountInitializer: ApplicationRunner,
    adminProperties: AdminProperties
) {

    private val configuredEmail = Email.of(adminProperties.email)
    private val configuredPassword = AdminPassword.of(adminProperties.password)

    @AfterEach
    fun restoreConfiguredAdmin() {
        sync(configuredEmail, configuredPassword)
    }

    @Test
    @DisplayName("기동하면 설정의 관리자 하나와 그 비밀번호의 해시가 있다")
    fun createConfiguredAdminOnStartup() {
        val admin = admin()

        assertEquals(configuredEmail, admin.email)
        assertEquals(true, passwordHashPort.matches(configuredPassword, credential(admin.id).passwordHash))
    }

    @Test
    @DisplayName("설정이 같으면 계정과 해시를 바꾸지 않는다")
    fun keepAccountWhenSettingsAreSame() {
        val admin = admin()
        val hash = credential(admin.id).passwordHash.value

        sync(configuredEmail, configuredPassword)

        assertEquals(admin.id, admin().id)
        assertEquals(hash, credential(admin.id).passwordHash.value)
    }

    @Test
    @DisplayName("비밀번호를 바꾸면 해시를 새로 저장하고 로그인 거부를 푼다")
    fun changePassword() {
        val admin = admin()
        val locked = (1..AdminCredential.MAX_ATTEMPTS).fold(credential(admin.id)) { credential, _ -> credential.attempt(UserTestFixture.NOW) }
        transactionTemplate.executeWithoutResult { adminCredentialPersistencePort.save(locked) }
        val changed = AdminPassword.of("changed-admin-password")

        sync(configuredEmail, changed)

        val credential = credential(admin.id)
        assertEquals(admin.id, admin().id)
        assertEquals(true, passwordHashPort.matches(changed, credential.passwordHash))
        assertEquals(0, credential.attemptCount)
        assertNull(credential.lockedUntil)
    }

    @Test
    @DisplayName("이메일을 바꾸면 옛 관리자의 계정, 로그인 정보, 채널 바인딩을 지우고 탈퇴한 사용자로 저장하며, 되돌리면 새 계정을 만든다")
    fun replaceAdmin() {
        val old = admin()
        channelBindingPersistencePort.save(UserTestFixture.activeBinding(old.id, SubscriptionChannel.SLACK))
        val otherEmail = Email.of("${UUID.randomUUID()}@kachi.com")

        sync(otherEmail, configuredPassword)

        assertEquals(otherEmail, admin().email)
        assertNull(userPersistencePort.findById(old.id))
        assertNull(transactionTemplate.execute { adminCredentialPersistencePort.findByUserIdForUpdate(old.id) })
        assertEquals(emptyList(), channelBindingPersistencePort.findAllByUserId(old.id))
        assertEquals(true, withdrawnUserJpaRepository.existsById(old.id.value))

        sync(configuredEmail, configuredPassword)

        assertEquals(configuredEmail, admin().email)
        assertNotEquals(old.id, admin().id)
    }

    @Test
    @DisplayName("로그인 정보가 없는 관리자를 인스턴스 둘이 함께 맞춰도 모두 성공한다")
    fun syncConcurrently() {
        val admin = admin()
        transactionTemplate.executeWithoutResult { adminCredentialPersistencePort.deleteByUserId(admin.id) }

        startTwoInstances()

        assertEquals(admin.id, admin().id)
        assertEquals(true, passwordHashPort.matches(configuredPassword, credential(admin.id).passwordHash))
    }

    @Test
    @DisplayName("관리자가 없을 때 인스턴스 둘이 함께 떠도 모두 성공하고 관리자는 하나다")
    fun registerConcurrently() {
        val old = admin()
        transactionTemplate.executeWithoutResult {
            adminCredentialPersistencePort.deleteByUserId(old.id)
            userPersistencePort.deleteById(old.id)
        }

        startTwoInstances()

        assertNotEquals(old.id, admin().id)
        assertEquals(true, passwordHashPort.matches(configuredPassword, credential(admin().id).passwordHash))
    }

    @Test
    @DisplayName("일반 사용자가 쓰는 이메일이면 실패하고 관리자를 바꾸지 않는다")
    fun rejectEmailOfOrdinaryUser() {
        val email = Email.of("${UUID.randomUUID()}@kachi.com")
        userPersistencePort.save(User.register(email, Nickname.of("rgunny"), AuthProvider.LOCAL, null, UserTestFixture.NOW))

        assertFailsWith<AdminEmailInUseException> { sync(email, configuredPassword) }

        assertEquals(configuredEmail, admin().email)
    }

    private fun sync(email: Email, password: AdminPassword) {
        adminAccountService.sync(SyncAdminAccountCommand(email, password))
    }

    private fun startTwoInstances() {
        Executors.newFixedThreadPool(2).use { executor ->
            executor.invokeAll(List(2) { Callable { adminAccountInitializer.run(DefaultApplicationArguments()) } })
                .forEach { it.get() }
        }
    }

    private fun admin(): User = userPersistencePort.findAllByRole(UserRole.ADMIN).single()

    private fun credential(userId: UserId): AdminCredential {
        return assertNotNull(transactionTemplate.execute { adminCredentialPersistencePort.findByUserIdForUpdate(userId) })
    }
}
