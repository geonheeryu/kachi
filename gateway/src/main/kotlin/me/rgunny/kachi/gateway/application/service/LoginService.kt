package me.rgunny.kachi.gateway.application.service

import me.rgunny.kachi.gateway.application.port.inbound.session.ExchangeLoginCodeUseCase
import me.rgunny.kachi.gateway.application.port.inbound.session.LogoutUseCase
import me.rgunny.kachi.gateway.application.port.outbound.auth.AuthTokenPort
import me.rgunny.kachi.gateway.domain.LoginTokens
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
        authTokenPort.revoke(tokens.refreshToken)
    }
}
