package me.rgunny.kachi.gateway.adapter.inbound.web.session

import jakarta.servlet.http.HttpServletRequest
import me.rgunny.kachi.gateway.adapter.session.LoginTokensCodec
import me.rgunny.kachi.gateway.application.port.inbound.session.LogoutUseCase
import me.rgunny.kachi.gateway.domain.LoginTokens

/**
 * 브라우저의 요청에 붙은 로그인 세션.
 */
object LoginSession {

    /** 토큰을 담은 새 세션을 만드는 함수. */
    fun start(request: HttpServletRequest, tokens: LoginTokens) {
        request.getSession(false)?.invalidate()
        val session = request.getSession(true)
        session.setAttribute(LoginTokensCodec.ATTRIBUTE, LoginTokensCodec.encode(tokens))
        // 겹친 첫 요청들이 서로 다른 CSRF token을 만들지 않게 로그인할 때 정함
        SessionCsrfTokenRepository.issue(session)
    }

    /** 로그인을 끝내고 브라우저의 세션 쿠키를 지우는 함수. */
    fun end(request: HttpServletRequest, logoutUseCase: LogoutUseCase) {
        val session = request.getSession(false) ?: return
        logoutUseCase.logout(session.id)
        session.invalidate()
    }

    fun exists(request: HttpServletRequest): Boolean {
        return request.getSession(false)?.getAttribute(LoginTokensCodec.ATTRIBUTE) != null
    }
}
