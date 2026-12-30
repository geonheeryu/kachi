package me.rgunny.kachi.gateway.adapter.inbound.web.security

import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import me.rgunny.kachi.gateway.adapter.inbound.web.GatewayError
import me.rgunny.kachi.gateway.adapter.inbound.web.GatewayErrorWriter
import me.rgunny.kachi.gateway.adapter.inbound.web.session.LoginSession
import org.springframework.http.HttpStatus
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.web.access.AccessDeniedHandler
import org.springframework.stereotype.Component

/**
 * CSRF token을 확인하지 못한 요청에 답하는 handler.
 *
 * token은 세션에 있어, 세션이 없는 브라우저의 쓰기 요청도 여기로 온다.
 */
@Component
class CsrfDeniedHandler(
    private val errorWriter: GatewayErrorWriter
) : AccessDeniedHandler {

    override fun handle(
        request: HttpServletRequest,
        response: HttpServletResponse,
        accessDeniedException: AccessDeniedException
    ) {
        if (LoginSession.exists(request)) {
            errorWriter.write(response, HttpStatus.FORBIDDEN, GatewayError.INVALID_CSRF_TOKEN)
        } else {
            errorWriter.write(response, HttpStatus.UNAUTHORIZED, GatewayError.LOGIN_REQUIRED)
        }
    }
}
