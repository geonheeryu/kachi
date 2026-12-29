package me.rgunny.kachi.notification.worker.adapter.outbound.sender

import io.netty.channel.ConnectTimeoutException
import io.netty.handler.ssl.SslHandshakeTimeoutException
import io.netty.handler.timeout.ReadTimeoutException
import io.netty.handler.timeout.WriteTimeoutException
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.web.reactive.function.client.WebClientRequestException
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.TimeoutException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@DisplayName("VendorHttpExceptionClassifier")
class VendorHttpExceptionClassifierTest {

    @ParameterizedTest(name = "{0}")
    @MethodSource("requestNotSentCauses")
    @DisplayName("RequestNotSentException은 직접 던져도 WebClientRequestException으로 감싸도 보내지 못함이다")
    fun notSent(name: String, cause: Throwable) {
        val exception = RequestNotSentException(cause)

        assertTrue(VendorHttpExceptionClassifier.isNotSent(exception), "expected not sent for $name")
        assertTrue(VendorHttpExceptionClassifier.isNotSent(wrapped(exception)), "expected not sent for wrapped $name")
    }

    @Test
    @DisplayName("cause chain 깊숙이 있는 RequestNotSentException도 보내지 못함이다")
    fun notSentDeepInCauseChain() {
        val exception = IllegalStateException(
            "outer",
            wrapped(RuntimeException("middle", RequestNotSentException(ConnectException("Connection refused")))),
        )

        assertTrue(VendorHttpExceptionClassifier.isNotSent(exception))
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("outcomeUnknownExceptions")
    @DisplayName("RequestNotSentException이 없는 예외는 직접 던져도 WebClientRequestException으로 감싸도 보내지 못함이 아니다")
    fun outcomeUnknown(name: String, exception: Throwable) {
        assertFalse(VendorHttpExceptionClassifier.isNotSent(exception), "expected outcome unknown for $name")
        assertFalse(VendorHttpExceptionClassifier.isNotSent(wrapped(exception)), "expected outcome unknown for wrapped $name")
    }

    @Test
    @DisplayName("연결 timeout만 연결 timeout으로 판정하고 연결 거부와 응답 timeout은 아니다")
    fun connectTimeout() {
        assertTrue(VendorHttpExceptionClassifier.isConnectTimeout(wrapped(ConnectTimeoutException("connection timed out"))))
        assertTrue(
            VendorHttpExceptionClassifier.isConnectTimeout(wrapped(RequestNotSentException(ConnectTimeoutException("connection timed out"))))
        )
        assertFalse(VendorHttpExceptionClassifier.isConnectTimeout(wrapped(ConnectException("Connection refused"))))
        assertFalse(VendorHttpExceptionClassifier.isConnectTimeout(wrapped(ReadTimeoutException.INSTANCE)))
    }

    @Test
    @DisplayName("예외 이름은 cause chain의 클래스 이름을 바깥에서 안쪽 순서로 잇고 예외 message를 싣지 않는다")
    fun exceptionNames() {
        val exception = wrapped(RequestNotSentException(ConnectException("Connection refused: $ADDRESS_MARKER")))

        val names = VendorHttpExceptionClassifier.exceptionNames(exception)

        assertEquals("WebClientRequestException<-RequestNotSentException<-ConnectException", names)
    }

    @Test
    @DisplayName("cause chain에 순환이 있어도 판정과 예외 이름 만들기가 끝난다")
    fun cyclicCauseChain() {
        val outer = IllegalStateException("outer")
        val inner = IllegalArgumentException("inner", outer)
        outer.initCause(inner)

        assertFalse(VendorHttpExceptionClassifier.isNotSent(outer))
        assertFalse(VendorHttpExceptionClassifier.isConnectTimeout(outer))
        assertEquals("IllegalStateException<-IllegalArgumentException", VendorHttpExceptionClassifier.exceptionNames(outer))
    }

    private fun wrapped(cause: Throwable): WebClientRequestException {
        return WebClientRequestException(cause, HttpMethod.POST, URI.create(ADDRESS_MARKER), HttpHeaders())
    }

    companion object {
        private const val ADDRESS_MARKER = "https://hooks.slack.test/services/address-marker"

        @JvmStatic
        fun requestNotSentCauses(): List<Arguments> {
            return listOf(
                Arguments.of("ConnectException", ConnectException("Connection refused")),
                Arguments.of("ConnectTimeoutException", ConnectTimeoutException("connection timed out")),
                Arguments.of("SocketException(Network is unreachable)", SocketException("Network is unreachable")),
                Arguments.of("UnknownHostException", UnknownHostException("hooks.slack.test")),
                Arguments.of("SSLHandshakeException", SSLHandshakeException("certificate rejected")),
            )
        }

        @JvmStatic
        fun outcomeUnknownExceptions(): List<Arguments> {
            return listOf(
                Arguments.of("ConnectException", ConnectException("Connection refused")),
                Arguments.of("NoRouteToHostException", NoRouteToHostException("No route to host")),
                Arguments.of("UnknownHostException", UnknownHostException("hooks.slack.test")),
                Arguments.of("SslHandshakeTimeoutException", SslHandshakeTimeoutException("handshake timed out")),
                Arguments.of("ReadTimeoutException", ReadTimeoutException.INSTANCE),
                Arguments.of("WriteTimeoutException", WriteTimeoutException.INSTANCE),
                Arguments.of("SocketException(Connection reset)", SocketException("Connection reset")),
                Arguments.of("IOException(Broken pipe)", IOException("Broken pipe")),
                Arguments.of("TimeoutException", TimeoutException("reactor timeout")),
                Arguments.of("SocketTimeoutException", SocketTimeoutException("socket timeout")),
                Arguments.of("SSLException", SSLException("ssl failure")),
                Arguments.of("SSLHandshakeException", SSLHandshakeException("certificate rejected")),
                Arguments.of("RuntimeException", RuntimeException("unexpected")),
            )
        }
    }
}
