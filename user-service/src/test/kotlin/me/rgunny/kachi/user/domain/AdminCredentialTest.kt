package me.rgunny.kachi.user.domain

import me.rgunny.kachi.user.fixture.UserTestFixture
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@DisplayName("AdminCredential")
class AdminCredentialTest {

    private val now = UserTestFixture.NOW
    private val lockDuration = Duration.ofMinutes(15)
    private val hash = PasswordHash.of("{bcrypt}first")
    private val credential = AdminCredential.create(UserId.newId(), hash)

    @Test
    @DisplayName("아홉 번째 시도까지는 로그인을 거부하지 않는다")
    fun allowNineAttempts() {
        val attempted = attempt(credential, times = 9)

        assertEquals(9, attempted.attemptCount)
        assertEquals(0, credential.attemptCount)
        assertFalse(attempted.isLocked(now))
    }

    @Test
    @DisplayName("열 번째 시도부터 15분 동안 로그인을 거부한다")
    fun lockAfterTenAttempts() {
        val locked = attempt(credential, times = 10)

        assertTrue(locked.isLocked(now.plus(lockDuration).minusNanos(1)))
        assertFalse(locked.isLocked(now.plus(lockDuration)))
    }

    @Test
    @DisplayName("거부하는 동안에는 시도를 세지 않는다")
    fun rejectAttemptWhileLocked() {
        val locked = attempt(credential, times = 10)

        assertFailsWith<IllegalStateException> { locked.attempt(now) }
    }

    @Test
    @DisplayName("거부가 끝난 뒤의 시도는 첫 번째부터 다시 센다")
    fun countFromOneAfterLock() {
        val attempted = attempt(credential, times = 10).attempt(now.plus(lockDuration))

        assertEquals(1, attempted.attemptCount)
        assertNull(attempted.lockedUntil)
    }

    @Test
    @DisplayName("열 번째 시도의 비밀번호가 맞으면 횟수와 거부를 지운다")
    fun clearAttemptsOnSuccess() {
        val locked = attempt(credential, times = 10)
        val succeeded = locked.succeed()

        assertEquals(0, succeeded.attemptCount)
        assertFalse(succeeded.isLocked(now))
        assertEquals(hash, succeeded.passwordHash)
        assertTrue(locked.isLocked(now))
    }

    @Test
    @DisplayName("비밀번호를 바꾸면 횟수와 거부를 지운다")
    fun clearAttemptsOnPasswordChange() {
        val locked = attempt(credential, times = 10)
        val changed = locked.changePassword(PasswordHash.of("{bcrypt}second"))

        assertEquals(PasswordHash.of("{bcrypt}second"), changed.passwordHash)
        assertEquals(0, changed.attemptCount)
        assertNull(changed.lockedUntil)
        assertEquals(hash, locked.passwordHash)
        assertEquals(10, locked.attemptCount)
    }

    @Test
    @DisplayName("거부 끝 시각은 시도 횟수를 다 쓴 로그인 정보에만 있다")
    fun requireLockOnlyAfterTenAttempts() {
        val userId = credential.userId

        assertEquals(10, AdminCredential.restore(userId, hash, attemptCount = 10, lockedUntil = now).attemptCount)
        assertFailsWith<IllegalArgumentException> { AdminCredential.restore(userId, hash, attemptCount = 10, lockedUntil = null) }
        assertFailsWith<IllegalArgumentException> { AdminCredential.restore(userId, hash, attemptCount = 9, lockedUntil = now) }
        assertFailsWith<IllegalArgumentException> { AdminCredential.restore(userId, hash, attemptCount = 11, lockedUntil = now) }
    }

    private fun attempt(credential: AdminCredential, times: Int): AdminCredential {
        return (1..times).fold(credential) { current, _ -> current.attempt(now) }
    }
}
