package me.rgunny.kachi.gateway.adapter.inbound.web.security

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import me.rgunny.kachi.gateway.adapter.inbound.web.session.LoginSession
import me.rgunny.kachi.gateway.application.port.inbound.session.LogoutUseCase
import org.springframework.security.core.Authentication
import org.springframework.security.web.authentication.logout.LogoutHandler
import org.springframework.stereotype.Component

/**
 * Spring Security가 세션을 지우기 전에 refresh token을 폐기하는 handler.
 */
@Component
class RevokeTokenLogoutHandler(
    private val logoutUseCase: LogoutUseCase
) : LogoutHandler {

    override fun logout(
        request: HttpServletRequest,
        response: HttpServletResponse,
        authentication: Authentication?
    ) {
        LoginSession.tokens(request)?.let(logoutUseCase::logout)
    }
}
