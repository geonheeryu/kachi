package me.rgunny.kachi.gateway.adapter.inbound.web

import java.net.ConnectException
import java.net.http.HttpConnectTimeoutException
import java.net.http.HttpTimeoutException
import kotlin.test.assertEquals
import me.rgunny.kachi.gateway.application.exception.AuthServiceException
import me.rgunny.kachi.gateway.application.exception.TokenRefreshTimeoutException
import org.junit.jupiter.api.Test
import org.springframework.http.HttpStatus
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.web.client.ResourceAccessException
import org.springframework.web.servlet.function.ServerRequest

class UpstreamFailureResponseTest {

    private val request = ServerRequest.create(MockHttpServletRequest("GET", "/api/v1/me"), emptyList())

    @Test
    fun `연결이 제한 시간을 넘기거나 거부되면 502다`() {
        for (cause in listOf(HttpConnectTimeoutException("connect timed out"), ConnectException("refused"))) {
            assertEquals(HttpStatus.BAD_GATEWAY, UpstreamFailureResponse.of(ResourceAccessException("I/O error", cause), request).statusCode())
        }
    }

    @Test
    fun `응답이나 다른 요청의 재발급이 제한 시간을 넘기면 504다`() {
        val exception = ResourceAccessException("I/O error", HttpTimeoutException("request timed out"))

        assertEquals(HttpStatus.GATEWAY_TIMEOUT, UpstreamFailureResponse.of(exception, request).statusCode())
        assertEquals(HttpStatus.GATEWAY_TIMEOUT, UpstreamFailureResponse.of(AuthServiceException(exception), request).statusCode())
        assertEquals(HttpStatus.GATEWAY_TIMEOUT, UpstreamFailureResponse.of(TokenRefreshTimeoutException(), request).statusCode())
    }
}
