package me.rgunny.kachi.user.application.service

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import me.rgunny.kachi.user.application.exception.AdminEmailInUseException
import me.rgunny.kachi.user.application.port.inbound.auth.model.SyncAdminAccountCommand
import me.rgunny.kachi.user.application.service.fake.FakeAdminCredentialPersistencePort
import me.rgunny.kachi.user.application.service.fake.FakeChannelBindingPersistencePort
import me.rgunny.kachi.user.application.service.fake.FakePasswordHashPort
import me.rgunny.kachi.user.application.service.fake.FakeSubscriptionPersistencePort
import me.rgunny.kachi.user.application.service.fake.FakeUserPersistencePort
import me.rgunny.kachi.user.application.service.fake.FakeWithdrawnUserPersistencePort
import me.rgunny.kachi.user.domain.AdminPassword
import me.rgunny.kachi.user.domain.Email
import me.rgunny.kachi.user.domain.KeywordId
import me.rgunny.kachi.user.domain.PasswordHash
import me.rgunny.kachi.user.domain.SubscriptionChannel
import me.rgunny.kachi.user.domain.User
import me.rgunny.kachi.user.domain.UserId
import me.rgunny.kachi.user.domain.UserRole
import me.rgunny.kachi.user.fixture.UserTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("AdminAccountService")
class AdminAccountServiceTest {

    private val ordinaryUser = UserTestFixture.user()
    private val users = FakeUserPersistencePort(mapOf(ordinaryUser.id to ordinaryUser))
    private val credentials = FakeAdminCredentialPersistencePort()
    private val subscriptions = FakeSubscriptionPersistencePort()
    private val bindings = FakeChannelBindingPersistencePort()
    private val withdrawnUsers = FakeWithdrawnUserPersistencePort()
    private val passwordHash = FakePasswordHashPort()
    private val service = AdminAccountService(
        users, credentials, subscriptions, bindings, withdrawnUsers, passwordHash, UserTestFixture.CLOCK
    )

    @Test
    @DisplayName("설정의 이메일을 쓰는 사용자가 없으면 관리자와 로그인 정보를 만든다")
    fun registerAdmin() {
        sync(ADMIN_EMAIL)

        assertEquals(Email.of(ADMIN_EMAIL), admin().email)
        assertEquals(passwordHash.hash(PASSWORD), hashOf(admin().id))
    }

    @Test
    @DisplayName("비밀번호를 바꾸면 계정은 그대로 두고 해시를 바꾼다")
    fun changePassword() {
        sync(ADMIN_EMAIL)
        val admin = admin()
        val changed = AdminPassword.of("changed-admin-password")

        sync(ADMIN_EMAIL, changed)

        assertEquals(admin.id, admin().id)
        assertEquals(passwordHash.hash(changed), hashOf(admin.id))
    }

    @Test
    @DisplayName("로그인 정보가 없는 관리자에게 로그인 정보를 만든다")
    fun createMissingCredential() {
        sync(ADMIN_EMAIL)
        credentials.deleteByUserId(admin().id)

        sync(ADMIN_EMAIL)

        assertEquals(passwordHash.hash(PASSWORD), hashOf(admin().id))
    }

    @Test
    @DisplayName("설정에서 빠진 관리자의 계정, 로그인 정보, 구독, 채널 바인딩을 지우고 일반 사용자의 것은 그대로 둔다")
    fun deleteAdminMissingFromSettings() {
        sync(ADMIN_EMAIL)
        val old = admin()
        listOf(old.id, ordinaryUser.id).forEach {
            subscriptions.save(UserTestFixture.subscription(it, KeywordId.newId()))
            bindings.save(UserTestFixture.activeBinding(it, SubscriptionChannel.SLACK))
        }

        sync("other-admin@kachi.com")

        assertEquals(Email.of("other-admin@kachi.com"), admin().email)
        assertNull(users.findById(old.id))
        assertNull(hashOf(old.id))
        assertEquals(emptyList(), subscriptions.findAllByUserId(old.id))
        assertEquals(emptyList(), bindings.findAllByUserId(old.id))
        assertEquals(ordinaryUser, users.findById(ordinaryUser.id))
        assertEquals(1, subscriptions.findAllByUserId(ordinaryUser.id).size)
        assertEquals(1, bindings.findAllByUserId(ordinaryUser.id).size)
    }

    @Test
    @DisplayName("지운 관리자의 식별자와 지운 시각을 탈퇴한 사용자로 저장한다")
    fun saveDeletedAdminAsWithdrawnUser() {
        sync(ADMIN_EMAIL)
        val old = admin()

        sync("other-admin@kachi.com")

        val withdrawnUser = withdrawnUsers.findAll().single()
        assertEquals(old.id, withdrawnUser.userId)
        assertEquals(UserTestFixture.NOW, withdrawnUser.withdrawnAt)
    }

    @Test
    @DisplayName("일반 사용자가 쓰는 이메일이면 실패하고 관리자를 바꾸지 않는다")
    fun rejectEmailOfOrdinaryUser() {
        sync(ADMIN_EMAIL)
        val admin = admin()

        assertFailsWith<AdminEmailInUseException> { sync(ordinaryUser.email.value) }

        assertEquals(admin.id, admin().id)
    }

    private fun sync(email: String, password: AdminPassword = PASSWORD) {
        service.sync(SyncAdminAccountCommand(Email.of(email), password))
    }

    private fun admin(): User = users.findAllByRole(UserRole.ADMIN).single()

    private fun hashOf(userId: UserId): PasswordHash? = credentials.findByUserIdForUpdate(userId)?.passwordHash

    private companion object {
        const val ADMIN_EMAIL = "admin@kachi.com"
        val PASSWORD = AdminPassword.of("correct-admin-password")
    }
}
