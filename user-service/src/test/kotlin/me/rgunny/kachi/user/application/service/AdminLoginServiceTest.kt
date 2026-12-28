package me.rgunny.kachi.user.application.service

import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import me.rgunny.kachi.user.application.exception.AdminLoginFailedException
import me.rgunny.kachi.user.application.port.inbound.admin.model.LoginAdminCommand
import me.rgunny.kachi.user.application.port.inbound.admin.model.LoginAdminResult
import me.rgunny.kachi.user.domain.Admin
import me.rgunny.kachi.user.domain.AdminLoginId
import me.rgunny.kachi.user.domain.AdminPassword
import me.rgunny.kachi.user.fake.FakeAdminPersistencePort
import me.rgunny.kachi.user.fake.FakePasswordHashPort
import me.rgunny.kachi.user.fake.FakeTokenPort
import me.rgunny.kachi.user.fixture.UserTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource

@DisplayName("AdminLoginService")
class AdminLoginServiceTest {

    private val attemptCountsAtMatch = mutableListOf<Int?>()
    private val passwordHash = FakePasswordHashPort(onMatch = { attemptCountsAtMatch += attemptCount() })
    private val admin = Admin.create(AdminLoginId.of(LOGIN_ID), passwordHash.hash(AdminPassword.of(PASSWORD)))
    private val admins = FakeAdminPersistencePort(admin)

    @ParameterizedTest
    @ValueSource(strings = [LOGIN_ID, " Kachi-Ops "])
    @DisplayName("로그인 아이디와 비밀번호가 맞으면 관리자의 access token을 발급하고 횟수를 지운다")
    fun loginWithPassword(loginId: String) {
        assertFailsWith<AdminLoginFailedException> { login(password = WRONG_PASSWORD) }

        val result = login(loginId = loginId)

        assertEquals("${admin.id}:ADMIN", result.accessToken)
        assertEquals(0, attemptCount())
    }

    @Test
    @DisplayName("비밀번호를 비교하기 전에 시도를 저장한다")
    fun recordAttemptBeforeMatch() {
        login()

        assertEquals(listOf<Int?>(1), attemptCountsAtMatch)
    }

    @ParameterizedTest
    @ValueSource(strings = ["other-ops", "admin@kachi.com", ""])
    @DisplayName("관리자의 로그인 아이디가 아니면 해시를 한 번 계산하고 거부하며 시도로 세지 않는다")
    fun rejectOtherLoginId(loginId: String) {
        assertFailsWith<AdminLoginFailedException> { login(loginId = loginId) }

        assertEquals(1, passwordHash.matchCount)
        assertEquals(0, attemptCount())
    }

    @ParameterizedTest
    @ValueSource(strings = [WRONG_PASSWORD, "short", "", TOO_LONG_PASSWORD, DECOY_PASSWORD])
    @DisplayName("비밀번호가 틀리거나 길이가 범위를 벗어나면 해시를 한 번 계산하고 시도로 센다")
    fun countWrongPassword(password: String) {
        assertFailsWith<AdminLoginFailedException> { login(password = password) }

        assertEquals(1, passwordHash.matchCount)
        assertEquals(1, attemptCount())
    }

    @Test
    @DisplayName("열 번 틀리면 15분 동안 맞는 비밀번호도 거부하고, 그 요청에도 해시를 한 번 계산한다")
    fun rejectWhileLocked() {
        repeat(Admin.MAX_ATTEMPTS) {
            assertFailsWith<AdminLoginFailedException> { login(password = WRONG_PASSWORD) }
        }

        assertFailsWith<AdminLoginFailedException> { login() }

        assertEquals(Admin.MAX_ATTEMPTS + 1, passwordHash.matchCount)
        assertEquals("${admin.id}:ADMIN", login(after = Duration.ofMinutes(15)).accessToken)
    }

    @ParameterizedTest
    @CsvSource("changed-ops, $PASSWORD", "$LOGIN_ID, changed-admin-password")
    @DisplayName("비밀번호를 확인하는 동안 로그인 아이디나 비밀번호가 바뀌면 거부하고 횟수를 지우지 않는다")
    fun rejectWhenLoginChanged(loginId: String, password: String) {
        val verified = assertNotNull(recorder().recordAttempt(admin.loginId))
        val changed = verified.changeLogin(AdminLoginId.of(loginId), passwordHash.hash(AdminPassword.of(password)))
        admins.save(changed.attempt(UserTestFixture.NOW))

        assertFailsWith<AdminLoginFailedException> { recorder().recordSuccess(verified) }

        assertEquals(1, attemptCount())
    }

    @Test
    @DisplayName("요청을 문자열로 바꿔도 로그인 아이디와 비밀번호가 드러나지 않는다")
    fun hideCommand() {
        val text = LoginAdminCommand(LOGIN_ID, PASSWORD).toString()

        assertFalse(LOGIN_ID in text)
        assertFalse(PASSWORD in text)
    }

    private fun login(
        loginId: String = LOGIN_ID,
        password: String = PASSWORD,
        after: Duration = Duration.ZERO
    ): LoginAdminResult {
        return AdminLoginService(recorder(after), passwordHash, FakeTokenPort()).login(LoginAdminCommand(loginId, password))
    }

    private fun recorder(after: Duration = Duration.ZERO): AdminLoginRecorder {
        return AdminLoginRecorder(admins, UserTestFixture.clockAfter(after))
    }

    private fun attemptCount(): Int? = admins.findForUpdate()?.attemptCount

    private companion object {
        const val LOGIN_ID = "kachi-ops"
        const val PASSWORD = "correct-admin-password"
        const val WRONG_PASSWORD = "wrong-admin-password"
        const val DECOY_PASSWORD = "decoy-admin-password"
        /** UTF-8로 73바이트인 비밀번호. */
        const val TOO_LONG_PASSWORD = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
    }
}
