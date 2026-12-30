package me.rgunny.kachi.notification.service.adapter.inbound.web.security

import me.rgunny.kachi.notification.service.adapter.inbound.web.response.ErrorCode
import org.springframework.security.core.AuthenticationException
import org.springframework.security.web.server.ServerAuthenticationEntryPoint
import org.springframework.stereotype.Component
import org.springframework.web.server.ServerWebExchange
import reactor.core.publisher.Mono

/** 서비스 토큰이 없거나 모르는 값인 요청에 401과 공통 오류 본문으로 답하는 entry point. */
@Component
class ServiceTokenEntryPoint(
    private val responseWriter: RejectionResponseWriter
) : ServerAuthenticationEntryPoint {

    override fun commence(exchange: ServerWebExchange, exception: AuthenticationException): Mono<Void> {
        return responseWriter.write(exchange, ErrorCode.SERVICE_TOKEN_REQUIRED)
    }
}
