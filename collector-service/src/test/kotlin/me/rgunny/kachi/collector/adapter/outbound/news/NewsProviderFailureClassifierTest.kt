package me.rgunny.kachi.collector.adapter.outbound.news

import io.netty.handler.timeout.ReadTimeoutException
import kotlinx.coroutines.CancellationException
import me.rgunny.kachi.collector.application.exception.NewsProviderException
import me.rgunny.kachi.collector.domain.NewsSource
import me.rgunny.kachi.collector.domain.ProviderFailureReason
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.springframework.core.ResolvableType
import org.springframework.core.codec.DecodingException
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.web.reactive.function.UnsupportedMediaTypeException
import org.springframework.web.reactive.function.client.WebClientRequestException
import org.springframework.web.reactive.function.client.WebClientResponseException
import org.xml.sax.SAXParseException
import java.io.IOException
import java.net.ConnectException
import java.net.URI
import kotlin.test.assertEquals
import kotlin.test.assertSame

/**
 * provider 호출 예외의 사유 분류를 확인하는 테스트.
 */
@DisplayName("NewsProviderFailureClassifier")
class NewsProviderFailureClassifierTest {

    @ParameterizedTest
    @CsvSource(
        "429, RATE_LIMITED",
        "400, CLIENT_ERROR",
        "401, CLIENT_ERROR",
        "404, CLIENT_ERROR",
        "500, SERVER_ERROR",
        "503, SERVER_ERROR"
    )
    @DisplayName("응답 status를 사유로 분류한다")
    fun classifyResponseStatus(statusCode: Int, expected: ProviderFailureReason) {
        val exception = WebClientResponseException.create(statusCode, "status", HttpHeaders.EMPTY, ByteArray(0), null)

        val classified = NewsProviderFailureClassifier.classify(NewsSource.GOOGLE, exception)

        assertEquals(expected, classified.failureReason)
        assertEquals(NewsSource.GOOGLE, classified.source)
        assertSame(exception, classified.cause)
    }

    @Test
    @DisplayName("요청 예외의 원인이 timeout이면 TIMEOUT으로 분류한다")
    fun classifyRequestTimeout() {
        val classified = NewsProviderFailureClassifier.classify(
            NewsSource.GOOGLE,
            requestException(ReadTimeoutException.INSTANCE)
        )

        assertEquals(ProviderFailureReason.TIMEOUT, classified.failureReason)
    }

    @Test
    @DisplayName("200 응답의 본문을 받다가 난 timeout은 TIMEOUT으로 분류한다")
    fun classifyBodyReadTimeout() {
        val classified = NewsProviderFailureClassifier.classify(NewsSource.GOOGLE, okResponseException(ReadTimeoutException.INSTANCE))

        assertEquals(ProviderFailureReason.TIMEOUT, classified.failureReason)
    }

    @Test
    @DisplayName("200 응답의 본문을 받다가 연결이 끊기면 NETWORK_ERROR로 분류한다")
    fun classifyBodyReadDisconnect() {
        val classified = NewsProviderFailureClassifier.classify(
            NewsSource.GOOGLE,
            okResponseException(IOException("Connection prematurely closed DURING response"))
        )

        assertEquals(ProviderFailureReason.NETWORK_ERROR, classified.failureReason)
    }

    @Test
    @DisplayName("200 응답인데 본문의 Content-Type을 읽을 수 없으면 INVALID_RESPONSE로 분류한다")
    fun classifyUnsupportedContentType() {
        val classified = NewsProviderFailureClassifier.classify(
            NewsSource.NAVER,
            okResponseException(
                UnsupportedMediaTypeException(MediaType.TEXT_HTML, listOf(MediaType.APPLICATION_JSON), ResolvableType.forClass(String::class.java))
            )
        )

        assertEquals(ProviderFailureReason.INVALID_RESPONSE, classified.failureReason)
    }

    @Test
    @DisplayName("timeout이 아닌 요청 예외는 NETWORK_ERROR로 분류한다")
    fun classifyRequestFailure() {
        val classified = NewsProviderFailureClassifier.classify(
            NewsSource.NAVER,
            requestException(ConnectException("Connection refused"))
        )

        assertEquals(ProviderFailureReason.NETWORK_ERROR, classified.failureReason)
    }

    @Test
    @DisplayName("본문을 읽지 못한 예외는 INVALID_RESPONSE로 분류한다")
    fun classifyUnreadableResponse() {
        val decoding = NewsProviderFailureClassifier.classify(NewsSource.NAVER, DecodingException("JSON decoding error"))
        val xml = NewsProviderFailureClassifier.classify(NewsSource.GOOGLE, SAXParseException("content is not allowed in prolog", null))

        assertEquals(ProviderFailureReason.INVALID_RESPONSE, decoding.failureReason)
        assertEquals(ProviderFailureReason.INVALID_RESPONSE, xml.failureReason)
    }

    @Test
    @DisplayName("분류하지 못한 예외는 UNKNOWN이다")
    fun classifyUnknown() {
        val classified = NewsProviderFailureClassifier.classify(NewsSource.FINNHUB, IllegalStateException("unexpected"))

        assertEquals(ProviderFailureReason.UNKNOWN, classified.failureReason)
    }

    @Test
    @DisplayName("coroutine 취소는 바꾸지 않고 그대로 던진다")
    fun rethrowCancellation() {
        val cancellation = CancellationException("cancelled")

        val thrown = assertThrows<CancellationException> {
            NewsProviderFailureClassifier.classifying(NewsSource.GOOGLE) { throw cancellation }
        }

        assertSame(cancellation, thrown)
    }

    @Test
    @DisplayName("block이 던진 예외를 NewsProviderException으로 바꿔 던진다")
    fun wrapBlockFailure() {
        val thrown = assertThrows<NewsProviderException> {
            NewsProviderFailureClassifier.classifying(NewsSource.GOOGLE) { throw IllegalStateException("unexpected") }
        }

        assertEquals(ProviderFailureReason.UNKNOWN, thrown.failureReason)
    }

    private fun okResponseException(cause: Throwable): WebClientResponseException {
        return WebClientResponseException.create(200, "OK", HttpHeaders.EMPTY, ByteArray(0), null).apply { initCause(cause) }
    }

    private fun requestException(cause: Throwable): WebClientRequestException {
        return WebClientRequestException(cause, HttpMethod.GET, URI.create("https://news.kachi.test/search"), HttpHeaders.EMPTY)
    }
}
