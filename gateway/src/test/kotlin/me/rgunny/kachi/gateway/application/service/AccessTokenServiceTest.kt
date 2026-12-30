package me.rgunny.kachi.gateway.application.service

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import me.rgunny.kachi.gateway.application.exception.LoginExpiredException
import me.rgunny.kachi.gateway.application.exception.TokenRefreshTimeoutException
import me.rgunny.kachi.gateway.domain.LoginTokens
import me.rgunny.kachi.gateway.fake.FakeAuthTokenPort
import me.rgunny.kachi.gateway.fake.FakeLoginSessionPort
import me.rgunny.kachi.gateway.fake.FakeRefreshLockPort
import me.rgunny.kachi.gateway.fake.MutableClock
import org.junit.jupiter.api.Test

class AccessTokenServiceTest {

    private val clock = Clock.fixed(NOW, ZoneOffset.UTC)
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
        assertEquals("refresh-1", sessions.sessions.getValue(SESSION).refreshToken)
        assertTrue(lock.owners.isEmpty())
    }

    @Test
    fun `한 세션의 요청이 겹쳐도 한 번만 재발급하고 모두 그 결과를 받는다`() {
        val auth = FakeAuthTokenPort(clock, delay = Duration.ofMillis(200))
        login(expiresIn = Duration.ZERO)
        val service = service(auth)

        val tokens = Executors.newVirtualThreadPerTaskExecutor().use { executor ->
            executor.invokeAll(List(20) { Callable { service.get(SESSION) } }).map { it.get() }
        }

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
        val auth = FakeAuthTokenPort(clock).apply { beforeRefreshResponse = { sessions.delete(SESSION) } }
        login(expiresIn = Duration.ZERO)

        assertFailsWith<LoginExpiredException> { service(auth).get(SESSION) }

        assertEquals(listOf("refresh-1"), auth.revoked)
        assertTrue(sessions.sessions.isEmpty())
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

    private fun service(auth: FakeAuthTokenPort, clock: Clock = this.clock): AccessTokenService {
        return AccessTokenService(sessions, lock, auth, clock)
    }

    private fun login(expiresIn: Duration, refreshToken: String = "refresh-0") {
        sessions.sessions[SESSION] = LoginTokens("access-0", NOW + expiresIn, refreshToken)
    }

    private companion object {
        const val SESSION = "session-1"
        val NOW: Instant = Instant.parse("2026-12-29T00:00:00Z")
    }
}
