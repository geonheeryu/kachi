package me.rgunny.kachi.user.application.service

import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import me.rgunny.kachi.user.application.port.inbound.admin.model.SyncAdminAccountCommand
import me.rgunny.kachi.user.domain.Admin
import me.rgunny.kachi.user.domain.AdminLoginId
import me.rgunny.kachi.user.domain.AdminPassword
import me.rgunny.kachi.user.fake.FakeAdminPersistencePort
import me.rgunny.kachi.user.fake.FakePasswordHashPort
import me.rgunny.kachi.user.fixture.UserTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("AdminAccountService")
class AdminAccountServiceTest {

    private val admins = FakeAdminPersistencePort()
    private val passwordHash = FakePasswordHashPort()
    private val service = AdminAccountService(admins, passwordHash)

    @Test
    @DisplayName("관리자가 없으면 설정의 로그인 아이디와 비밀번호로 만든다")
    fun createAdmin() {
        sync(LOGIN_ID, PASSWORD)

        assertEquals(LOGIN_ID, admin().loginId)
        assertEquals(passwordHash.hash(PASSWORD), admin().passwordHash)
    }

    @Test
    @DisplayName("설정이 같으면 시도 횟수도 바꾸지 않는다")
    fun keepAdminWhenSettingsAreSame() {
        sync(LOGIN_ID, PASSWORD)
        val attempted = admin().attempt(UserTestFixture.NOW)
        admins.save(attempted)

        sync(LOGIN_ID, PASSWORD)

        assertSame(attempted, admin())
    }

    @Test
    @DisplayName("비밀번호가 바뀌면 식별자는 그대로 두고 해시를 바꾼다")
    fun changePassword() {
        sync(LOGIN_ID, PASSWORD)
        val before = admin()
        val changed = AdminPassword.of("changed-admin-password")

        sync(LOGIN_ID, changed)

        assertEquals(before.id, admin().id)
        assertEquals(LOGIN_ID, admin().loginId)
        assertEquals(passwordHash.hash(changed), admin().passwordHash)
    }

    @Test
    @DisplayName("로그인 아이디가 바뀌면 식별자는 그대로 두고 아이디를 바꾼다")
    fun changeLoginId() {
        sync(LOGIN_ID, PASSWORD)
        val before = admin()
        val changed = AdminLoginId.of("kachi-admin")

        sync(changed, PASSWORD)

        assertEquals(before.id, admin().id)
        assertEquals(changed, admin().loginId)
        assertEquals(passwordHash.hash(PASSWORD), admin().passwordHash)
    }

    private fun sync(loginId: AdminLoginId, password: AdminPassword) {
        service.sync(SyncAdminAccountCommand(loginId, password))
    }

    private fun admin(): Admin = assertNotNull(admins.findForUpdate())

    private companion object {
        val LOGIN_ID = AdminLoginId.of("kachi-ops")
        val PASSWORD = AdminPassword.of("correct-admin-password")
    }
}
