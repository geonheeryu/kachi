package me.rgunny.kachi.notification.service.adapter.inbound.web.security

import me.rgunny.kachi.notification.service.adapter.inbound.web.response.ApiResponse
import me.rgunny.kachi.notification.service.adapter.inbound.web.response.ErrorCode
import me.rgunny.kachi.notification.service.adapter.inbound.web.response.ErrorResponse
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.security.core.AuthenticationException
import org.springframework.security.web.server.ServerAuthenticationEntryPoint
import org.springframework.stereotype.Component
import org.springframework.web.server.ServerWebExchange
import reactor.core.publisher.Mono
import tools.jackson.databind.json.JsonMapper

/**
 * access token이 없거나 유효하지 않은 요청에 401과 공통 오류 본문으로 답하는 entry point.
 */
@Component
class UnauthenticatedEntryPoint(
    private val jsonMapper: JsonMapper
) : ServerAuthenticationEntryPoint {

    override fun commence(exchange: ServerWebExchange, exception: AuthenticationException): Mono<Void> {
        val errorCode = ErrorCode.ACCESS_TOKEN_REQUIRED
        val response = exchange.response

        response.statusCode = errorCode.status
        response.headers.set(HttpHeaders.WWW_AUTHENTICATE, AUTHENTICATION_SCHEME)
        response.headers.contentType = MediaType.APPLICATION_JSON

        return response.writeWith(
            Mono.fromSupplier {
                response.bufferFactory().wrap(
                    jsonMapper.writeValueAsBytes(ApiResponse.failure(ErrorResponse.of(errorCode)))
                )
            }
        )
    }

    private companion object {
        const val AUTHENTICATION_SCHEME = "Bearer"
    }
}
