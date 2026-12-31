package me.rgunny.kachi.gateway.adapter.inbound.web.login

import me.rgunny.kachi.gateway.adapter.inbound.web.session.LoginSession
import me.rgunny.kachi.gateway.application.port.inbound.session.LogoutUseCase
import org.springframework.http.HttpStatusCode
import org.springframework.web.servlet.function.HandlerFilterFunction
import org.springframework.web.servlet.function.HandlerFunction
import org.springframework.web.servlet.function.ServerRequest
import org.springframework.web.servlet.function.ServerResponse

/**
 * 서비스의 응답이 [succeeded]이면 요청한 브라우저의 로그인 세션을 끝내는 필터.
 */
class EndLoginSessionFilter(
    private val logoutUseCase: LogoutUseCase,
    private val succeeded: (HttpStatusCode) -> Boolean
) : HandlerFilterFunction<ServerResponse, ServerResponse> {

    override fun filter(request: ServerRequest, next: HandlerFunction<ServerResponse>): ServerResponse {
        val response = next.handle(request)
        if (succeeded(response.statusCode())) {
            LoginSession.end(request.servletRequest(), logoutUseCase)
        }

        return response
    }
}
