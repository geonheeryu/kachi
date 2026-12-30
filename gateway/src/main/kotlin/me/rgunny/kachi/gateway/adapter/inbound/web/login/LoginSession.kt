package me.rgunny.kachi.gateway.adapter.inbound.web.login

import jakarta.servlet.http.HttpServletRequest
import me.rgunny.kachi.gateway.adapter.inbound.web.security.SessionCsrfTokenRepository
import me.rgunny.kachi.gateway.adapter.session.LoginTokensCodec
import me.rgunny.kachi.gateway.application.port.inbound.session.LogoutUseCase
import me.rgunny.kachi.gateway.domain.LoginTokens

/**
 * 브라우저의 요청에 붙은 로그인 세션.
 */
object LoginSession {

    /**
     * 토큰을 담은 새 세션을 만드는 함수.
     *
     * 로그인하기 전의 세션을 이어 쓰면 그 식별자를 심은 공격자도 로그인된다.
     */
    fun start(request: HttpServletRequest, tokens: LoginTokens) {
        request.getSession(false)?.invalidate()
        val session = request.getSession(true)
        session.setAttribute(LoginTokensCodec.ATTRIBUTE, LoginTokensCodec.encode(tokens))
        // 겹친 첫 요청들이 서로 다른 CSRF token을 만들지 않게 로그인할 때 정함
        SessionCsrfTokenRepository.issue(session)
    }

    /** 세션의 refresh token을 폐기하고 세션을 지우는 함수. */
    fun end(request: HttpServletRequest, logoutUseCase: LogoutUseCase) {
        tokens(request)?.let(logoutUseCase::logout)
        request.getSession(false)?.invalidate()
    }

    /** 세션에 보관한 토큰을 읽는 함수(로그인하지 않은 요청은 null). */
    fun tokens(request: HttpServletRequest): LoginTokens? {
        return (request.getSession(false)?.getAttribute(LoginTokensCodec.ATTRIBUTE) as? String)?.let(LoginTokensCodec::decode)
    }

    fun exists(request: HttpServletRequest): Boolean = tokens(request) != null
}
