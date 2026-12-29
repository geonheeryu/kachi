package me.rgunny.kachi.gateway.adapter.inbound.web

import java.net.http.HttpConnectTimeoutException
import java.net.http.HttpTimeoutException
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.web.servlet.function.ServerRequest
import org.springframework.web.servlet.function.ServerResponse

/**
 * 서비스에서 응답을 받지 못했을 때 브라우저에 보내는 응답.
 */
object UpstreamFailureResponse {

    private val log = LoggerFactory.getLogger(javaClass)

    /** 연결한 서비스가 제한 시간 안에 답하지 않으면 504, 연결하지 못하면 502로 답하는 함수. */
    fun of(exception: Throwable, request: ServerRequest): ServerResponse {
        val causes = generateSequence(exception) { it.cause }.toList()
        val timedOut = causes.any { it is HttpTimeoutException && it !is HttpConnectTimeoutException }
        val status = if (timedOut) HttpStatus.GATEWAY_TIMEOUT else HttpStatus.BAD_GATEWAY

        // 예외 메시지를 뺀 원인의 종류(소셜 로그인의 code가 든 주소가 로그에 남지 않음)
        log.warn(
            "서비스에서 응답을 받지 못함: method={}, status={}, cause={}",
            request.method(),
            status.value(),
            causes.last().javaClass.simpleName
        )

        return ServerResponse.status(status)
            .contentType(MediaType.APPLICATION_JSON)
            .body(BODY)
    }

    private val BODY = mapOf(
        "success" to false,
        "data" to null,
        "error" to mapOf("code" to "UPSTREAM_UNAVAILABLE", "message" to "서비스가 응답하지 않습니다")
    )
}
