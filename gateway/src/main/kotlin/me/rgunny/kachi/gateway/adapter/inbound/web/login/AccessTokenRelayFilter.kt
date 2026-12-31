package me.rgunny.kachi.gateway.adapter.inbound.web.login

import me.rgunny.kachi.gateway.adapter.inbound.web.GatewayError
import me.rgunny.kachi.gateway.adapter.inbound.web.UpstreamFailureResponse
import me.rgunny.kachi.gateway.application.exception.AuthServiceException
import me.rgunny.kachi.gateway.application.exception.LoginExpiredException
import me.rgunny.kachi.gateway.application.exception.TokenRefreshTimeoutException
import me.rgunny.kachi.gateway.application.port.inbound.session.GetAccessTokenUseCase
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.servlet.function.HandlerFilterFunction
import org.springframework.web.servlet.function.HandlerFunction
import org.springframework.web.servlet.function.ServerRequest
import org.springframework.web.servlet.function.ServerResponse

/**
 * 로그인 세션의 access token을 넣어 서비스로 전달하고, 세션이 없는 요청은 전달하지 않는 필터.
 */
@Component
class AccessTokenRelayFilter(
    private val getAccessTokenUseCase: GetAccessTokenUseCase
) : HandlerFilterFunction<ServerResponse, ServerResponse> {

    override fun filter(request: ServerRequest, next: HandlerFunction<ServerResponse>): ServerResponse {
        val session = request.servletRequest().getSession(false) ?: return loginRequired()

        val accessToken = try {
            getAccessTokenUseCase.get(session.id)
        } catch (_: LoginExpiredException) {
            // 저장소에서 이미 지운 세션을 응답할 때 다시 저장하면 IllegalStateException
            session.invalidate()
            return loginRequired()
        } catch (exception: TokenRefreshTimeoutException) {
            return UpstreamFailureResponse.of(exception, request)
        } catch (exception: AuthServiceException) {
            return UpstreamFailureResponse.of(exception, request)
        }

        return next.handle(
            ServerRequest.from(request)
                .headers { it.setBearerAuth(accessToken) }
                .build()
        )
    }

    private fun loginRequired(): ServerResponse {
        return ServerResponse.status(HttpStatus.UNAUTHORIZED)
            .contentType(MediaType.APPLICATION_JSON)
            .body(GatewayError.LOGIN_REQUIRED.body)
    }
}
