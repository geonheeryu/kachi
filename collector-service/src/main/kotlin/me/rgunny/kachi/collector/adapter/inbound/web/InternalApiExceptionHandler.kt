package me.rgunny.kachi.collector.adapter.inbound.web

import me.rgunny.kachi.collector.adapter.inbound.web.response.ApiResponse
import me.rgunny.kachi.collector.adapter.inbound.web.response.ErrorCode
import me.rgunny.kachi.collector.application.exception.CollectorErrorCode
import me.rgunny.kachi.collector.application.exception.CollectorException
import me.rgunny.kachi.collector.application.exception.CollectorOutboxErrorCode
import me.rgunny.kachi.collector.application.exception.NewsProviderErrorCode
import org.slf4j.LoggerFactory
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.server.ServerWebInputException

/**
 * 내부 API가 던진 예외를 `ApiResponse` 오류 응답으로 옮기는 예외 핸들러.
 *
 * application 예외는 전부 [CollectorException]이고 [CollectorErrorCode]를 가지므로 타입이 아니라 코드로 분기한다.
 * HTTP status는 application이 아니라 web [ErrorCode]가 갖는다.
 */
@RestControllerAdvice
class InternalApiExceptionHandler {

    @ExceptionHandler(CollectorException::class)
    fun handleCollectorException(exception: CollectorException): ResponseEntity<ApiResponse<Unit>> {
        val errorCode = ERROR_CODES[exception.errorCode]

        // 매핑이 없는 실패는 응답 규약을 정하지 않은 경로다. 200으로 새지 않게 500으로 막고 원인을 남긴다.
        if (errorCode == null) {
            log.error("Unmapped internal API failure: code={}", exception.errorCode.code, exception)
            return failure(ErrorCode.INTERNAL_ERROR, message = null)
        }
        if (errorCode == ErrorCode.NEWS_PROVIDER_CALL_FAILED) {
            logNewsProviderFailure(exception)
        }

        return failure(errorCode, exception.message)
    }

    /**
     * enum/UUID처럼 타입이 맞지 않는 파라미터는 WebFlux가 자체 오류 body로 응답한다.
     * 내부 API 응답은 성공/실패가 같은 형식이어야 하므로 여기서 잡아 바꾼다.
     */
    @ExceptionHandler(ServerWebInputException::class)
    fun handleInvalidInput(exception: ServerWebInputException): ResponseEntity<ApiResponse<Unit>> {
        return failure(ErrorCode.INVALID_INTERNAL_REQUEST, exception.reason)
    }

    private fun failure(errorCode: ErrorCode, message: String?): ResponseEntity<ApiResponse<Unit>> {
        return ResponseEntity.status(errorCode.status)
            .body(ApiResponse.failure(errorCode, message))
    }

    private fun logNewsProviderFailure(exception: CollectorException) {
        if (exception.errorCode == NewsProviderErrorCode.UNKNOWN) {
            log.warn("News provider health check failed: code={}", exception.errorCode.code, exception)
            return
        }
        log.warn("News provider health check failed: message={}", exception.message)
    }

    private companion object {
        val log = LoggerFactory.getLogger(InternalApiExceptionHandler::class.java)

        val ERROR_CODES: Map<CollectorErrorCode, ErrorCode> = mapOf(
            CollectorOutboxErrorCode.OUTBOX_NOT_FOUND to ErrorCode.COLLECTOR_OUTBOX_NOT_FOUND,
            CollectorOutboxErrorCode.OUTBOX_NOT_RECOVERABLE to ErrorCode.COLLECTOR_OUTBOX_NOT_RECOVERABLE,
            NewsProviderErrorCode.TIMEOUT to ErrorCode.NEWS_PROVIDER_CALL_FAILED,
            NewsProviderErrorCode.RATE_LIMITED to ErrorCode.NEWS_PROVIDER_CALL_FAILED,
            NewsProviderErrorCode.CLIENT_ERROR to ErrorCode.NEWS_PROVIDER_CALL_FAILED,
            NewsProviderErrorCode.SERVER_ERROR to ErrorCode.NEWS_PROVIDER_CALL_FAILED,
            NewsProviderErrorCode.NETWORK_ERROR to ErrorCode.NEWS_PROVIDER_CALL_FAILED,
            NewsProviderErrorCode.INVALID_RESPONSE to ErrorCode.NEWS_PROVIDER_CALL_FAILED,
            NewsProviderErrorCode.UNKNOWN to ErrorCode.NEWS_PROVIDER_CALL_FAILED
        )
    }
}
