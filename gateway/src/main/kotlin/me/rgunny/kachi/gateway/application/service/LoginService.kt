package me.rgunny.kachi.gateway.application.service

import me.rgunny.kachi.gateway.application.exception.GatewayException
import me.rgunny.kachi.gateway.application.port.inbound.session.ExchangeLoginCodeUseCase
import me.rgunny.kachi.gateway.application.port.inbound.session.LogoutUseCase
import me.rgunny.kachi.gateway.application.port.outbound.auth.AuthTokenPort
import me.rgunny.kachi.gateway.application.port.outbound.auth.model.LoginTokens
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/**
 * 로그인 코드의 교환과 로그아웃을 맡는 서비스.
 */
@Service
class LoginService(
    private val authTokenPort: AuthTokenPort
) : ExchangeLoginCodeUseCase, LogoutUseCase {

    override fun exchange(code: String, browserKey: String): LoginTokens {
        return authTokenPort.exchange(code, browserKey)
    }

    override fun logout(tokens: LoginTokens) {
        try {
            authTokenPort.revoke(tokens.refreshToken)
        } catch (exception: GatewayException) {
            // 폐기하지 못한 refresh token은 gateway 밖으로 나간 적이 없음
            log.warn("refresh token을 폐기하지 못함: cause={}", exception.cause?.javaClass?.simpleName)
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(LoginService::class.java)
    }
}
