package me.rgunny.kachi.gateway.application.service

import java.time.Clock
import java.time.Duration
import java.time.Instant
import me.rgunny.kachi.gateway.application.exception.GatewayException
import me.rgunny.kachi.gateway.application.exception.LoginExpiredException
import me.rgunny.kachi.gateway.application.exception.LoginRejectedException
import me.rgunny.kachi.gateway.application.exception.TokenRefreshTimeoutException
import me.rgunny.kachi.gateway.application.port.inbound.session.GetAccessTokenUseCase
import me.rgunny.kachi.gateway.application.port.outbound.auth.AuthTokenPort
import me.rgunny.kachi.gateway.application.port.outbound.session.LoginSessionPort
import me.rgunny.kachi.gateway.application.port.outbound.session.RefreshLockPort
import me.rgunny.kachi.gateway.domain.LoginTokens
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * 세션의 access token을 내주고, 끝나 가면 재발급하는 서비스.
 */
@Service
class AccessTokenService(
    private val loginSessionPort: LoginSessionPort,
    private val refreshLockPort: RefreshLockPort,
    private val authTokenPort: AuthTokenPort,
    private val clock: Clock
) : GetAccessTokenUseCase {

    override fun get(sessionId: String): String {
        val deadline = Instant.now(clock) + WAIT_LIMIT

        while (true) {
            // 1. 다른 요청이 재발급했을 수 있어 매번 저장된 토큰을 다시 읽는다.
            val tokens = find(sessionId)
            if (!tokens.needsRefresh(Instant.now(clock))) {
                return tokens.accessToken
            }

            // 2. lock을 얻은 요청 하나만 재발급한다.
            val owner = refreshLockPort.tryAcquire(sessionId)
            if (owner != null) {
                return refreshAndRelease(sessionId, owner)
            }

            // 3. 얻지 못한 요청은 그 결과를 기다린다.
            if (!Instant.now(clock).isBefore(deadline)) {
                throw TokenRefreshTimeoutException()
            }
            Thread.sleep(POLL_INTERVAL)
        }
    }

    private fun refreshAndRelease(sessionId: String, owner: String): String {
        try {
            // 토큰을 읽은 뒤 lock을 얻기 전에 끝난 재발급의 결과
            val latest = find(sessionId)
            if (!latest.needsRefresh(Instant.now(clock))) {
                return latest.accessToken
            }

            return refresh(sessionId, latest).accessToken
        } finally {
            refreshLockPort.release(sessionId, owner)
        }
    }

    private fun refresh(sessionId: String, tokens: LoginTokens): LoginTokens {
        val refreshed = try {
            authTokenPort.refresh(tokens.refreshToken)
        } catch (exception: LoginRejectedException) {
            loginSessionPort.remove(sessionId)
            throw LoginExpiredException(exception)
        }

        // 재발급하는 사이에 로그아웃한 세션
        if (!loginSessionPort.replace(sessionId, refreshed)) {
            revoke(refreshed)
            throw LoginExpiredException()
        }

        return refreshed
    }

    private fun find(sessionId: String): LoginTokens {
        return loginSessionPort.find(sessionId) ?: throw LoginExpiredException()
    }

    private fun revoke(tokens: LoginTokens) {
        try {
            authTokenPort.revoke(tokens.refreshToken)
        } catch (exception: GatewayException) {
            log.warn("로그아웃한 세션의 새 refresh token을 폐기하지 못함: cause={}", exception.javaClass.simpleName)
        }
    }

    companion object {

        /**
         * 다른 요청의 재발급을 기다리는 시간.
         *
         * 인증 API의 연결과 응답 제한 시간(AuthTokenClientConfig)을 더한 값보다 짧으면 끝날 재발급을 기다리지 않고 504로 답한다.
         */
        internal val WAIT_LIMIT: Duration = Duration.ofSeconds(6)
        private val POLL_INTERVAL: Duration = Duration.ofMillis(50)
        private val log = LoggerFactory.getLogger(AccessTokenService::class.java)
    }
}
