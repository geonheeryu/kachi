package me.rgunny.kachi.gateway.adapter.inbound.web.security

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import me.rgunny.kachi.gateway.adapter.inbound.web.login.LoginSession
import me.rgunny.kachi.gateway.application.port.inbound.session.LogoutUseCase
import org.slf4j.LoggerFactory
import org.springframework.security.core.Authentication
import org.springframework.security.web.authentication.logout.LogoutHandler
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClientException

/**
 * 세션을 지우기 전에 refresh token을 폐기하는 handler.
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
        val tokens = LoginSession.tokens(request) ?: return

        try {
            logoutUseCase.logout(tokens)
        } catch (exception: RestClientException) {
            // 폐기하지 못해도 세션은 지워짐(남은 refresh token은 gateway 밖으로 나간 적이 없음)
            log.warn("refresh token을 폐기하지 못함: cause={}", exception.javaClass.simpleName)
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(RevokeTokenLogoutHandler::class.java)
    }
}
