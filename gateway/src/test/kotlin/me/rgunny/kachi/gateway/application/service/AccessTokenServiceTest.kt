package me.rgunny.kachi.gateway.application.service

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import me.rgunny.kachi.gateway.application.exception.LoginExpiredException
import me.rgunny.kachi.gateway.application.exception.TokenRefreshTimeoutException
import me.rgunny.kachi.gateway.config.AuthTokenClientConfig
import me.rgunny.kachi.gateway.domain.LoginTokens
import me.rgunny.kachi.gateway.domain.UserLogin
import me.rgunny.kachi.gateway.fake.FakeAuthTokenPort
import me.rgunny.kachi.gateway.fake.FakeLoginSessionPort
import me.rgunny.kachi.gateway.fake.FakeRefreshLockPort
import me.rgunny.kachi.gateway.fixture.UserLoginFixture.NOW
import me.rgunny.kachi.gateway.support.MutableClock
import org.junit.jupiter.api.Test

class AccessTokenServiceTest {

    private val clock = MutableClock(NOW)
    private val sessions = FakeLoginSessionPort()
    private val lock = FakeRefreshLockPort()

    @Test
    fun `끝나지 않은 access token은 재발급하지 않는다`() {
        val auth = FakeAuthTokenPort(clock)
        login(expiresIn = Duration.ofSeconds(31))

        assertEquals("access-0", service(auth).get(SESSION))
        assertEquals(0, auth.refreshCount.get())
    }

    @Test
    fun `끝나기 30초 전부터 재발급해 세션에 저장한다`() {
        val auth = FakeAuthTokenPort(clock)
        login(expiresIn = Duration.ofSeconds(30))

        assertEquals("access-1", service(auth).get(SESSION))
        assertEquals("refresh-1", sessions.sessions.getValue(SESSION).tokens.refreshToken)
        assertTrue(lock.owners.isEmpty())
    }

    @Test
    fun `한 세션의 요청이 겹쳐도 한 번만 재발급하고 모두 그 결과를 받는다`() {
        val refreshing = CountDownLatch(1)
        val gate = CountDownLatch(1)
        val auth = FakeAuthTokenPort(clock).apply {
            beforeRefreshResponse = {
                refreshing.countDown()
                gate.await()
            }
        }
        login(expiresIn = Duration.ZERO)
        val service = service(auth)

        // 1. 한 요청의 재발급이 답을 기다리는 동안 다른 요청이 lock을 얻지 못하고 기다리게 한다.
        val first = CompletableFuture.supplyAsync { service.get(SESSION) }
        assertTrue(refreshing.await(10, TimeUnit.SECONDS))
        clock.clearReads()
        val second = CompletableFuture.supplyAsync { service.get(SESSION) }
        assertTrue(clock.awaitReads(READS_UNTIL_WAITING))

        // 2. 재발급이 끝나면 둘 다 그 토큰을 받는다.
        gate.countDown()
        val tokens = listOf(first, second).map { it.get(10, TimeUnit.SECONDS) }

        assertEquals(setOf("access-1"), tokens.toSet())
        assertEquals(1, auth.refreshCount.get())
    }

    @Test
    fun `refresh token이 거절되면 세션을 지운다`() {
        login(expiresIn = Duration.ZERO, refreshToken = "used")

        assertFailsWith<LoginExpiredException> { service(FakeAuthTokenPort(clock)).get(SESSION) }

        assertTrue(sessions.sessions.isEmpty())
        assertTrue(lock.owners.isEmpty())
    }

    @Test
    fun `재발급하는 사이에 로그아웃하면 새 refresh token을 폐기한다`() {
        val auth = FakeAuthTokenPort(clock).apply { beforeRefreshResponse = { sessions.remove(SESSION) } }
        login(expiresIn = Duration.ZERO)

        assertFailsWith<LoginExpiredException> { service(auth).get(SESSION) }

        assertEquals(listOf("refresh-1"), auth.revoked)
        assertTrue(sessions.sessions.isEmpty())
    }

    @Test
    fun `로그인한 지 30일이 되면 쓰고 있어도 세션을 지우고 refresh token을 폐기한다`() {
        val auth = FakeAuthTokenPort(clock)
        login(expiresIn = Duration.ofMinutes(15), loggedInAt = NOW - Duration.ofDays(30))

        assertFailsWith<LoginExpiredException> { service(auth).get(SESSION) }

        assertTrue(sessions.sessions.isEmpty())
        assertEquals(listOf("refresh-0"), auth.revoked)
    }

    @Test
    fun `재발급해도 로그인한 시각은 바뀌지 않는다`() {
        val loggedInAt = NOW - Duration.ofDays(30) + Duration.ofSeconds(1)
        login(expiresIn = Duration.ZERO, loggedInAt = loggedInAt)

        assertEquals("access-1", service(FakeAuthTokenPort(clock)).get(SESSION))

        assertEquals(loggedInAt, sessions.sessions.getValue(SESSION).loggedInAt)
    }

    @Test
    fun `세션이 없으면 다시 로그인해야 한다`() {
        assertFailsWith<LoginExpiredException> { service(FakeAuthTokenPort(clock)).get(SESSION) }
    }

    @Test
    fun `다른 요청의 재발급이 끝나지 않으면 제한 시간 뒤에 포기한다`() {
        login(expiresIn = Duration.ZERO)
        lock.tryAcquire(SESSION)
        val ticking = MutableClock(NOW, step = Duration.ofSeconds(1))

        assertFailsWith<TokenRefreshTimeoutException> { service(FakeAuthTokenPort(ticking), ticking).get(SESSION) }
    }

    @Test
    fun `기다리는 요청은 다른 요청의 재발급이 제한 시간을 다 쓰고 끝날 때까지 포기하지 않는다`() {
        val refresh = AuthTokenClientConfig.CONNECT_TIMEOUT + AuthTokenClientConfig.READ_TIMEOUT

        assertTrue(AccessTokenService.WAIT_LIMIT > refresh)
    }

    private fun service(auth: FakeAuthTokenPort, clock: Clock = this.clock): AccessTokenService {
        return AccessTokenService(sessions, lock, auth, clock)
    }

    private fun login(expiresIn: Duration, refreshToken: String = "refresh-0", loggedInAt: Instant = NOW) {
        sessions.sessions[SESSION] = UserLogin.restore(LoginTokens("access-0", NOW + expiresIn, refreshToken), loggedInAt)
    }

    private companion object {
        const val SESSION = "session-1"

        /** 요청 하나가 lock을 얻지 못하고 기다리기 시작할 때까지 시계를 읽는 횟수(기한, 만료 확인, 제한 시간 확인). */
        const val READS_UNTIL_WAITING = 3
    }
}
