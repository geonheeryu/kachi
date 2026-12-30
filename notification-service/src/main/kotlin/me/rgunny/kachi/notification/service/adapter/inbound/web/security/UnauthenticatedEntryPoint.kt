package me.rgunny.kachi.notification.service.adapter.inbound.web.security

import me.rgunny.kachi.notification.service.adapter.inbound.web.response.ErrorCode
import org.springframework.http.HttpHeaders
import org.springframework.security.core.AuthenticationException
import org.springframework.security.web.server.ServerAuthenticationEntryPoint
import org.springframework.stereotype.Component
import org.springframework.web.server.ServerWebExchange
import reactor.core.publisher.Mono

/**
 * access token이 없거나 유효하지 않은 요청에 401과 공통 오류 본문으로 답하는 entry point.
 */
@Component
class UnauthenticatedEntryPoint(
    private val responseWriter: RejectionResponseWriter
) : ServerAuthenticationEntryPoint {

    override fun commence(exchange: ServerWebExchange, exception: AuthenticationException): Mono<Void> {
        exchange.response.headers.set(HttpHeaders.WWW_AUTHENTICATE, AUTHENTICATION_SCHEME)

        return responseWriter.write(exchange, ErrorCode.ACCESS_TOKEN_REQUIRED)
    }

    private companion object {
        const val AUTHENTICATION_SCHEME = "Bearer"
    }
}
