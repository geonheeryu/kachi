package me.rgunny.kachi.user.application.service

import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import me.rgunny.kachi.user.application.exception.AdminLoginFailedException
import me.rgunny.kachi.user.application.port.inbound.auth.model.LoginAdminCommand
import me.rgunny.kachi.user.application.port.inbound.auth.model.LoginAdminResult
import me.rgunny.kachi.user.application.port.outbound.auth.TokenPort
import me.rgunny.kachi.user.application.service.fake.FakeAdminCredentialPersistencePort
import me.rgunny.kachi.user.application.service.fake.FakePasswordHashPort
import me.rgunny.kachi.user.application.service.fake.FakeUserPersistencePort
import me.rgunny.kachi.user.application.token.IssuedToken
import me.rgunny.kachi.user.application.token.ParsedToken
import me.rgunny.kachi.user.domain.AdminCredential
import me.rgunny.kachi.user.domain.AdminPassword
import me.rgunny.kachi.user.domain.Email
import me.rgunny.kachi.user.domain.Nickname
import me.rgunny.kachi.user.domain.User
import me.rgunny.kachi.user.domain.UserId
import me.rgunny.kachi.user.domain.UserRole
import me.rgunny.kachi.user.fixture.UserTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@DisplayName("AdminLoginService")
class AdminLoginServiceTest {

    private val admin = User.registerAdmin(Email.of(ADMIN_EMAIL), Nickname.of("admin"), UserTestFixture.NOW)
    private val ordinaryUser = UserTestFixture.user()
    private val users = FakeUserPersistencePort(listOf(admin, ordinaryUser).associateBy { it.id })
    private val credentials = FakeAdminCredentialPersistencePort()
    private val passwordHash = FakePasswordHashPort()

    init {
        credentials.save(AdminCredential.create(admin.id, passwordHash.hash(AdminPassword.of(PASSWORD))))
    }

    @Test
    @DisplayName("비밀번호가 맞으면 관리자의 access token을 발급하고 횟수를 지우고 로그인 시각을 기록한다")
    fun loginWithPassword() {
        assertFailsWith<AdminLoginFailedException> { login(password = WRONG_PASSWORD) }

        val result = login()

        assertEquals("${admin.id}:ADMIN", result.accessToken)
        assertEquals(0, attemptCount())
        assertEquals(UserTestFixture.NOW, users.findById(admin.id)?.lastLoginAt)
    }

    @ParameterizedTest
    @ValueSource(strings = ["none@kachi.com", "rgunny@kachi.com", "not-an-email", ""])
    @DisplayName("관리자의 이메일이 아니면 해시를 한 번 계산하고 거부한다")
    fun rejectEmailOfNoAdmin(email: String) {
        assertFailsWith<AdminLoginFailedException> { login(email = email) }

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
        repeat(AdminCredential.MAX_ATTEMPTS) {
            assertFailsWith<AdminLoginFailedException> { login(password = WRONG_PASSWORD) }
        }

        assertFailsWith<AdminLoginFailedException> { login() }

        assertEquals(AdminCredential.MAX_ATTEMPTS + 1, passwordHash.matchCount)
        assertEquals("${admin.id}:ADMIN", login(after = Duration.ofMinutes(15)).accessToken)
    }

    @Test
    @DisplayName("비밀번호를 확인하는 동안 해시가 바뀌면 거부하고 횟수를 지우지 않는다")
    fun rejectWhenPasswordChanged() {
        val verified = assertNotNull(recorder().recordAttempt(admin.email))
        val changed = verified.changePassword(passwordHash.hash(AdminPassword.of("changed-admin-password")))
        credentials.save(changed.attempt(UserTestFixture.NOW))

        assertFailsWith<AdminLoginFailedException> { recorder().recordSuccess(verified) }

        assertEquals(1, attemptCount())
    }

    @Test
    @DisplayName("요청을 문자열로 바꿔도 이메일과 비밀번호가 드러나지 않는다")
    fun hideCommand() {
        val text = LoginAdminCommand(ADMIN_EMAIL, PASSWORD).toString()

        assertFalse(ADMIN_EMAIL in text)
        assertFalse(PASSWORD in text)
    }

    private fun login(
        email: String = ADMIN_EMAIL,
        password: String = PASSWORD,
        after: Duration = Duration.ZERO
    ): LoginAdminResult {
        return AdminLoginService(recorder(after), passwordHash, FakeTokenPort()).login(LoginAdminCommand(email, password))
    }

    private fun recorder(after: Duration = Duration.ZERO): AdminLoginRecorder {
        return AdminLoginRecorder(users, credentials, UserTestFixture.clockAfter(after))
    }

    private fun attemptCount(): Int? = credentials.findByUserIdForUpdate(admin.id)?.attemptCount

    /** 사용자 id와 역할을 이은 값을 access token으로 돌려주는 가짜 토큰 포트. */
    private class FakeTokenPort : TokenPort {

        override fun issueAccessToken(userId: UserId, role: UserRole): IssuedToken {
            return IssuedToken(id = "access-token-id", value = "$userId:$role", expiresAt = UserTestFixture.NOW)
        }

        override fun issueRefreshToken(userId: UserId): IssuedToken = error("관리자에게 refresh token을 발급하지 않는다")

        override fun parseToken(token: String): ParsedToken = error("토큰을 읽지 않는다")

        override fun isValid(token: String): Boolean = error("토큰을 읽지 않는다")
    }

    private companion object {
        const val ADMIN_EMAIL = "admin@kachi.com"
        const val PASSWORD = "correct-admin-password"
        const val WRONG_PASSWORD = "wrong-admin-password"
        const val DECOY_PASSWORD = "decoy-admin-password"
        /** UTF-8로 73바이트인 비밀번호. */
        const val TOO_LONG_PASSWORD = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
    }
}
