package me.rgunny.kachi.gateway.adapter.inbound.web.login

import me.rgunny.kachi.gateway.adapter.inbound.web.GatewayError
import me.rgunny.kachi.gateway.adapter.inbound.web.session.LoginSession
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.web.servlet.function.HandlerFilterFunction
import org.springframework.web.servlet.function.HandlerFunction
import org.springframework.web.servlet.function.ServerRequest
import org.springframework.web.servlet.function.ServerResponse

/**
 * 로그인 세션이 없는 요청을 서비스로 전달하지 않는 필터.
 */
class LoginRequiredFilter : HandlerFilterFunction<ServerResponse, ServerResponse> {

    override fun filter(request: ServerRequest, next: HandlerFunction<ServerResponse>): ServerResponse {
        if (LoginSession.exists(request.servletRequest())) {
            return next.handle(request)
        }

        return ServerResponse.status(HttpStatus.UNAUTHORIZED)
            .contentType(MediaType.APPLICATION_JSON)
            .body(GatewayError.LOGIN_REQUIRED.body)
    }
}
