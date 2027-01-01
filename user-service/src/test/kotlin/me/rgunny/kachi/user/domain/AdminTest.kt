package me.rgunny.kachi.user.domain

import me.rgunny.kachi.user.fixture.UserTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@DisplayName("Admin")
class AdminTest {

    private val now = UserTestFixture.NOW
    private val lockDuration = Duration.ofMinutes(15)
    private val loginId = AdminLoginId.of("kachi-ops")
    private val hash = PasswordHash.of("{bcrypt}first")
    private val admin = Admin.create(loginId, hash)

    @Test
    @DisplayName("아홉 번째 시도까지는 로그인을 거부하지 않는다")
    fun allowNineAttempts() {
        val attempted = attempt(admin, times = 9)

        assertEquals(9, attempted.attemptCount)
        assertEquals(0, admin.attemptCount)
        assertFalse(attempted.isLocked(now))
    }

    @Test
    @DisplayName("열 번째 시도부터 15분 동안 로그인을 거부한다")
    fun lockAfterTenAttempts() {
        val locked = attempt(admin, times = 10)

        assertTrue(locked.isLocked(now.plus(lockDuration).minusNanos(1)))
        assertFalse(locked.isLocked(now.plus(lockDuration)))
    }

    @Test
    @DisplayName("거부하는 동안에는 시도를 세지 않는다")
    fun rejectAttemptWhileLocked() {
        val locked = attempt(admin, times = 10)

        assertFailsWith<IllegalStateException> { locked.attempt(now) }
    }

    @Test
    @DisplayName("거부가 끝난 뒤의 시도는 첫 번째부터 다시 센다")
    fun countFromOneAfterLock() {
        val attempted = attempt(admin, times = 10).attempt(now.plus(lockDuration))

        assertEquals(1, attempted.attemptCount)
        assertNull(attempted.lockedUntil)
    }

    @Test
    @DisplayName("열 번째 시도의 비밀번호가 맞으면 횟수와 거부를 지운다")
    fun clearAttemptsOnSuccess() {
        val locked = attempt(admin, times = 10)
        val succeeded = locked.succeed()

        assertEquals(0, succeeded.attemptCount)
        assertNull(succeeded.lockedUntil)
        assertEquals(loginId, succeeded.loginId)
        assertEquals(hash, succeeded.passwordHash)
        assertTrue(locked.isLocked(now))
    }

    @Test
    @DisplayName("로그인 아이디와 비밀번호를 바꾸면 식별자는 그대로이고 횟수와 거부를 지운다")
    fun keepIdOnLoginChange() {
        val locked = attempt(admin, times = 10)
        val changed = locked.changeLogin(AdminLoginId.of("kachi-ops-2"), PasswordHash.of("{bcrypt}second"))

        assertEquals(admin.id, changed.id)
        assertEquals(AdminLoginId.of("kachi-ops-2"), changed.loginId)
        assertEquals(PasswordHash.of("{bcrypt}second"), changed.passwordHash)
        assertEquals(0, changed.attemptCount)
        assertNull(changed.lockedUntil)
        assertEquals(loginId, locked.loginId)
        assertEquals(hash, locked.passwordHash)
        assertEquals(10, locked.attemptCount)
    }

    @Test
    @DisplayName("거부 끝 시각은 시도 횟수를 다 쓴 관리자에게만 있다")
    fun requireLockOnlyAfterTenAttempts() {
        assertEquals(10, restore(attemptCount = 10, lockedUntil = now).attemptCount)
        assertFailsWith<IllegalArgumentException> { restore(attemptCount = 10, lockedUntil = null) }
        assertFailsWith<IllegalArgumentException> { restore(attemptCount = 9, lockedUntil = now) }
        assertFailsWith<IllegalArgumentException> { restore(attemptCount = 11, lockedUntil = now) }
    }

    @Test
    @DisplayName("로그인 아이디나 비밀번호를 바꿀 때마다 버전이 1씩 오른다")
    fun raiseVersionOnLoginChange() {
        val loginIdChanged = admin.changeLogin(AdminLoginId.of("kachi-ops-2"), hash)
        val passwordChanged = loginIdChanged.changeLogin(loginIdChanged.loginId, PasswordHash.of("{bcrypt}second"))

        assertEquals(0, admin.loginVersion)
        assertEquals(1, loginIdChanged.loginVersion)
        assertEquals(2, passwordChanged.loginVersion)
    }

    @Test
    @DisplayName("로그인 시도와 성공은 버전을 바꾸지 않는다")
    fun keepVersionOnLogin() {
        val changed = admin.changeLogin(loginId, PasswordHash.of("{bcrypt}second"))

        assertEquals(1, changed.attempt(now).loginVersion)
        assertEquals(1, changed.attempt(now).succeed().loginVersion)
    }

    @Test
    @DisplayName("로그인 정보의 버전은 음수일 수 없다")
    fun rejectNegativeVersion() {
        assertFailsWith<IllegalArgumentException> { restore(loginVersion = -1) }
    }

    private fun restore(loginVersion: Int = 0, attemptCount: Int = 0, lockedUntil: Instant? = null): Admin {
        return Admin.restore(admin.id, loginId, hash, loginVersion, attemptCount, lockedUntil)
    }

    private fun attempt(admin: Admin, times: Int): Admin {
        return (1..times).fold(admin) { current, _ -> current.attempt(now) }
    }
}
