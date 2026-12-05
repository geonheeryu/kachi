package me.rgunny.kachi.collector.adapter.outbound.news

import io.netty.channel.ConnectTimeoutException
import io.netty.handler.timeout.ReadTimeoutException
import io.netty.handler.timeout.WriteTimeoutException
import kotlinx.coroutines.CancellationException
import me.rgunny.kachi.collector.application.exception.NewsProviderErrorCode
import me.rgunny.kachi.collector.application.exception.NewsProviderException
import me.rgunny.kachi.collector.domain.NewsSource
import org.springframework.core.codec.CodecException
import org.springframework.core.io.buffer.DataBufferLimitException
import org.springframework.http.HttpStatus
import org.springframework.web.reactive.function.client.WebClientRequestException
import org.springframework.web.reactive.function.client.WebClientResponseException
import org.xml.sax.SAXException
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeoutException

/**
 * provider 호출 예외를 수집 실패 사유로 분류하는 분류기.
 */
object NewsProviderFailureClassifier {

    /**
     * [block]을 실행하고, 던져진 예외를 [NewsProviderException]으로 바꿔 던진다.
     *
     * coroutine 취소는 바꾸지 않고 그대로 던진다.
     */
    inline fun <T> classifying(source: NewsSource, block: () -> T): T {
        return try {
            block()
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            throw classify(source, exception)
        }
    }

    fun classify(source: NewsSource, exception: Exception): NewsProviderException {
        return NewsProviderException(
            source = source,
            errorCode = errorCodeOf(exception),
            detail = exception.message,
            cause = exception
        )
    }

    private fun errorCodeOf(exception: Exception): NewsProviderErrorCode {
        return when {
            exception.hasCauseMatching(::isTimeout) -> NewsProviderErrorCode.TIMEOUT
            exception is WebClientResponseException && exception.statusCode.isError ->
                errorCodeOf(exception.statusCode.value())
            exception.hasCauseMatching(::isUnreadableResponse) -> NewsProviderErrorCode.INVALID_RESPONSE
            // 원인에 IOException이 없는 오류 아닌 status의 응답 예외(지원하지 않는 Content-Type)
            exception is WebClientResponseException && !exception.hasCauseMatching { it is IOException } ->
                NewsProviderErrorCode.INVALID_RESPONSE
            // 오류가 아닌 status의 응답 예외(본문 수신 중 끊긴 연결)
            exception is WebClientResponseException -> NewsProviderErrorCode.NETWORK_ERROR
            exception is WebClientRequestException -> NewsProviderErrorCode.NETWORK_ERROR
            else -> NewsProviderErrorCode.UNKNOWN
        }
    }

    private fun errorCodeOf(errorStatusCode: Int): NewsProviderErrorCode {
        return when {
            errorStatusCode == HttpStatus.TOO_MANY_REQUESTS.value() -> NewsProviderErrorCode.RATE_LIMITED
            errorStatusCode in 400..499 -> NewsProviderErrorCode.CLIENT_ERROR
            else -> NewsProviderErrorCode.SERVER_ERROR
        }
    }

    private fun isTimeout(exception: Throwable): Boolean {
        return exception is SocketTimeoutException ||
            exception is ConnectTimeoutException ||
            exception is ReadTimeoutException ||
            exception is WriteTimeoutException ||
            exception is TimeoutException
    }

    private fun isUnreadableResponse(exception: Throwable): Boolean {
        return exception is CodecException ||
            exception is DataBufferLimitException ||
            exception is SAXException
    }

    private fun Throwable.hasCauseMatching(predicate: (Throwable) -> Boolean): Boolean {
        var current: Throwable? = this
        while (current != null) {
            if (predicate(current)) {
                return true
            }
            current = current.cause
        }
        return false
    }
}
