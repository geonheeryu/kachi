package me.rgunny.kachi.gateway.adapter.inbound.web.security

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import me.rgunny.kachi.gateway.adapter.inbound.web.session.LoginSession
import me.rgunny.kachi.gateway.application.port.inbound.session.LogoutUseCase
import org.springframework.security.core.Authentication
import org.springframework.security.web.authentication.logout.LogoutHandler
import org.springframework.stereotype.Component

/**
 * 로그아웃한 브라우저의 로그인 세션을 끝내는 handler.
 */
@Component
class EndLoginSessionLogoutHandler(
    private val logoutUseCase: LogoutUseCase
) : LogoutHandler {

    override fun logout(
        request: HttpServletRequest,
        response: HttpServletResponse,
        authentication: Authentication?
    ) {
        LoginSession.end(request, logoutUseCase)
    }
}
