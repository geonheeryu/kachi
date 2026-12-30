package me.rgunny.kachi.gateway.adapter.inbound.web.login

import me.rgunny.kachi.gateway.adapter.inbound.web.session.LoginSession
import me.rgunny.kachi.gateway.application.port.inbound.session.LogoutUseCase
import org.springframework.stereotype.Component
import org.springframework.web.servlet.function.HandlerFilterFunction
import org.springframework.web.servlet.function.HandlerFunction
import org.springframework.web.servlet.function.ServerRequest
import org.springframework.web.servlet.function.ServerResponse

/**
 * 소셜 로그인을 시작하는 브라우저의 이전 로그인 세션을 끝내는 필터.
 *
 * provider에서 돌아온 요청에는 `Strict` 쿠키가 실리지 않아 callback에서는 이전 세션을 알 수 없다.
 */
@Component
class PreviousLoginFilter(
    private val logoutUseCase: LogoutUseCase
) : HandlerFilterFunction<ServerResponse, ServerResponse> {

    override fun filter(request: ServerRequest, next: HandlerFunction<ServerResponse>): ServerResponse {
        val response = next.handle(request)
        if (response.statusCode().is3xxRedirection) {
            LoginSession.end(request.servletRequest(), logoutUseCase)
        }

        return response
    }
}
