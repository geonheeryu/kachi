package me.rgunny.kachi.gateway.adapter.inbound.web.session

import jakarta.servlet.http.HttpServletRequest
import me.rgunny.kachi.gateway.adapter.session.UserLoginCodec
import me.rgunny.kachi.gateway.application.port.inbound.session.LogoutUseCase
import me.rgunny.kachi.gateway.domain.UserLogin

/**
 * 브라우저의 요청에 붙은 로그인 세션.
 */
object LoginSession {

    /** 로그인을 담은 새 세션을 만드는 함수. */
    fun start(request: HttpServletRequest, login: UserLogin) {
        request.getSession(false)?.invalidate()
        val session = request.getSession(true)
        session.setAttribute(UserLoginCodec.ATTRIBUTE, UserLoginCodec.encode(login))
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
        return request.getSession(false)?.getAttribute(UserLoginCodec.ATTRIBUTE) != null
    }
}
