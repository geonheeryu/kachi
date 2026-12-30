package me.rgunny.kachi.gateway.adapter.inbound.web

import java.net.http.HttpConnectTimeoutException
import java.net.http.HttpTimeoutException
import me.rgunny.kachi.gateway.application.exception.TokenRefreshTimeoutException
import org.slf4j.LoggerFactory
import org.springframework.cloud.gateway.server.mvc.common.MvcUtils
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.web.servlet.function.ServerRequest
import org.springframework.web.servlet.function.ServerResponse

/**
 * 서비스에서 응답을 받지 못했을 때 브라우저에 보내는 응답.
 */
object UpstreamFailureResponse {

    private val log = LoggerFactory.getLogger(javaClass)

    /** 응답을 받지 못한 원인에 맞는 응답을 만드는 함수. */
    fun of(exception: Throwable, request: ServerRequest): ServerResponse {
        val causes = generateSequence(exception) { it.cause }.toList()
        val timedOut = causes.any {
            it is TokenRefreshTimeoutException || (it is HttpTimeoutException && it !is HttpConnectTimeoutException)
        }
        val status = if (timedOut) HttpStatus.GATEWAY_TIMEOUT else HttpStatus.BAD_GATEWAY

        // 예외 메시지를 뺀 예외와 원인의 종류(소셜 로그인의 code가 든 주소가 로그에 남지 않음)
        log.warn(
            "서비스에서 응답을 받지 못함: route={}, method={}, status={}, exception={}, cause={}",
            request.attributes()[MvcUtils.GATEWAY_ROUTE_ID_ATTR],
            request.method(),
            status.value(),
            exception.javaClass.simpleName,
            causes.last().javaClass.simpleName
        )

        return ServerResponse.status(status)
            .contentType(MediaType.APPLICATION_JSON)
            .body(GatewayError.UPSTREAM_UNAVAILABLE.body)
    }
}
