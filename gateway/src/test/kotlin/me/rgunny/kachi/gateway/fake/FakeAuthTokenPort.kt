package me.rgunny.kachi.gateway.fake

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import me.rgunny.kachi.gateway.application.exception.LoginRejectedException
import me.rgunny.kachi.gateway.application.port.outbound.auth.AuthTokenPort
import me.rgunny.kachi.gateway.domain.LoginTokens

/**
 * refresh token을 한 번만 받아 주는 [AuthTokenPort]의 대역.
 */
class FakeAuthTokenPort(
    private val clock: Clock,
    private val delay: Duration = Duration.ZERO
) : AuthTokenPort {

    val revoked = CopyOnWriteArrayList<String>()
    val refreshCount = AtomicInteger()
    var beforeRefreshResponse: () -> Unit = {}

    @Volatile
    private var validRefreshToken: String? = "refresh-0"

    override fun exchange(code: String, browserKey: String): LoginTokens = error("쓰지 않는 함수")

    override fun refresh(refreshToken: String): LoginTokens {
        val count = refreshCount.incrementAndGet()
        if (refreshToken != validRefreshToken) {
            throw LoginRejectedException()
        }
        validRefreshToken = "refresh-$count"
        Thread.sleep(delay)
        beforeRefreshResponse()

        return LoginTokens("access-$count", Instant.now(clock) + Duration.ofMinutes(15), "refresh-$count")
    }

    override fun revoke(refreshToken: String) {
        revoked += refreshToken
    }
}
