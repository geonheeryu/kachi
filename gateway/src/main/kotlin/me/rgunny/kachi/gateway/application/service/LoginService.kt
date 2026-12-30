package me.rgunny.kachi.gateway.application.service

import java.time.Clock
import java.time.Instant
import me.rgunny.kachi.gateway.application.exception.GatewayException
import me.rgunny.kachi.gateway.application.port.inbound.session.ExchangeLoginCodeUseCase
import me.rgunny.kachi.gateway.application.port.inbound.session.LogoutUseCase
import me.rgunny.kachi.gateway.application.port.outbound.auth.AuthTokenPort
import me.rgunny.kachi.gateway.application.port.outbound.session.LoginSessionPort
import me.rgunny.kachi.gateway.domain.UserLogin
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * 로그인 코드의 교환과 로그아웃을 맡는 서비스.
 */
@Service
class LoginService(
    private val authTokenPort: AuthTokenPort,
    private val loginSessionPort: LoginSessionPort,
    private val clock: Clock
) : ExchangeLoginCodeUseCase, LogoutUseCase {

    override fun exchange(code: String, browserKey: String): UserLogin {
        return UserLogin(authTokenPort.exchange(code, browserKey), loggedInAt = Instant.now(clock))
    }

    override fun logout(sessionId: String) {
        // 세션을 먼저 지워, 재발급 중인 요청이 저장하지 못하고 새 토큰을 스스로 폐기하게 함
        val login = loginSessionPort.remove(sessionId) ?: return

        try {
            authTokenPort.revoke(login.tokens.refreshToken)
        } catch (exception: GatewayException) {
            // 폐기하지 못한 refresh token은 gateway 밖으로 나간 적이 없음
            log.warn("refresh token을 폐기하지 못함: cause={}", exception.cause?.javaClass?.simpleName)
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(LoginService::class.java)
    }
}
