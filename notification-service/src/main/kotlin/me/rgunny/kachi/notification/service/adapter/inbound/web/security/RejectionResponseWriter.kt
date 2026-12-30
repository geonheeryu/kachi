package me.rgunny.kachi.notification.service.adapter.inbound.web.security

import me.rgunny.kachi.notification.service.adapter.inbound.web.response.ApiResponse
import me.rgunny.kachi.notification.service.adapter.inbound.web.response.ErrorCode
import me.rgunny.kachi.notification.service.adapter.inbound.web.response.ErrorResponse
import org.springframework.http.MediaType
import org.springframework.stereotype.Component
import org.springframework.web.server.ServerWebExchange
import reactor.core.publisher.Mono
import tools.jackson.databind.json.JsonMapper

/** 인증에서 거부한 요청의 응답에 공통 오류 본문을 쓰는 component. */
@Component
class RejectionResponseWriter(
    private val jsonMapper: JsonMapper
) {

    /** 응답에 오류 코드의 상태와 본문을 쓰는 함수. */
    fun write(exchange: ServerWebExchange, errorCode: ErrorCode): Mono<Void> {
        val response = exchange.response
        response.statusCode = errorCode.status
        response.headers.contentType = MediaType.APPLICATION_JSON

        return response.writeWith(
            Mono.fromSupplier {
                response.bufferFactory().wrap(
                    jsonMapper.writeValueAsBytes(ApiResponse.failure(ErrorResponse.of(errorCode)))
                )
            }
        )
    }
}
