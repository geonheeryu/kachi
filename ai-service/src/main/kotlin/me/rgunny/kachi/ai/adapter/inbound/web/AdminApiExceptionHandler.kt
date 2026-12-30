package me.rgunny.kachi.ai.adapter.inbound.web

import me.rgunny.kachi.ai.adapter.inbound.web.response.ApiResponse
import me.rgunny.kachi.ai.adapter.inbound.web.response.ErrorCode
import me.rgunny.kachi.ai.application.exception.AiCommonErrorCode
import me.rgunny.kachi.ai.application.exception.AiErrorCode
import me.rgunny.kachi.ai.application.exception.AiException
import me.rgunny.kachi.ai.application.exception.AiOutboxErrorCode
import me.rgunny.kachi.ai.application.exception.AiStoryErrorCode
import me.rgunny.kachi.ai.application.exception.AiStoryQuarantineErrorCode
import org.slf4j.LoggerFactory
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.method.annotation.HandlerMethodValidationException
import org.springframework.web.server.ServerWebInputException

/**
 * 운영 API가 던진 예외를 `ApiResponse` 오류 응답으로 옮기는 예외 핸들러.
 *
 * application 예외는 전부 [AiException]이고 [AiErrorCode]를 가지므로 타입이 아니라 코드로 분기한다.
 * HTTP status는 application이 아니라 web [ErrorCode]가 갖는다.
 */
@RestControllerAdvice
class AdminApiExceptionHandler {

    @ExceptionHandler(AiException::class)
    fun handleAiException(exception: AiException): ResponseEntity<ApiResponse<Unit>> {
        val errorCode = ERROR_CODES[exception.errorCode]

        // 응답 코드를 정하지 않은 실패
        if (errorCode == null) {
            log.error("Unmapped admin API failure: code={}", exception.errorCode.code, exception)

            return failure(ErrorCode.INTERNAL_ERROR, message = null)
        }

        return failure(errorCode, exception.message)
    }

    /**
     * 타입이 맞지 않는 파라미터의 오류를 `ApiResponse` 오류 응답으로 옮기는 함수.
     *
     * 여기서 잡지 않으면 WebFlux가 자체 형식의 body로 응답한다.
     */
    @ExceptionHandler(ServerWebInputException::class)
    fun handleInvalidInput(exception: ServerWebInputException): ResponseEntity<ApiResponse<Unit>> {
        return failure(ErrorCode.INVALID_REQUEST, exception.reason)
    }

    /**
     * 범위를 벗어난 파라미터의 오류를 `ApiResponse` 오류 응답으로 옮기는 함수.
     */
    @ExceptionHandler(HandlerMethodValidationException::class)
    fun handleOutOfRange(exception: HandlerMethodValidationException): ResponseEntity<ApiResponse<Unit>> {
        return failure(ErrorCode.INVALID_REQUEST, exception.allErrors.firstOrNull()?.defaultMessage)
    }

    private fun failure(errorCode: ErrorCode, message: String?): ResponseEntity<ApiResponse<Unit>> {
        return ResponseEntity.status(errorCode.status)
            .body(ApiResponse.failure(errorCode, message))
    }

    private companion object {
        val log = LoggerFactory.getLogger(AdminApiExceptionHandler::class.java)

        val ERROR_CODES: Map<AiErrorCode, ErrorCode> = mapOf(
            AiStoryQuarantineErrorCode.STORY_QUARANTINE_NOT_FOUND to ErrorCode.STORY_QUARANTINE_NOT_FOUND,
            AiStoryQuarantineErrorCode.STORY_QUARANTINE_NOT_RELEASABLE to ErrorCode.STORY_QUARANTINE_NOT_RELEASABLE,
            AiStoryErrorCode.STORY_RECORD_CONFLICT_EXHAUSTED to ErrorCode.STORY_CHANGED,
            AiStoryErrorCode.STORY_ARTICLE_NOT_FOUND to ErrorCode.STORY_ARTICLE_NOT_FOUND,
            AiStoryErrorCode.STORY_ARTICLE_NOT_EXCLUDED to ErrorCode.STORY_ARTICLE_NOT_EXCLUDED,
            AiStoryErrorCode.STORY_ARTICLE_NOT_EXCLUDABLE to ErrorCode.STORY_ARTICLE_NOT_EXCLUDABLE,
            AiOutboxErrorCode.OUTBOX_NOT_FOUND to ErrorCode.AI_OUTBOX_NOT_FOUND,
            AiOutboxErrorCode.OUTBOX_NOT_RECOVERABLE to ErrorCode.AI_OUTBOX_NOT_RECOVERABLE,
            AiCommonErrorCode.LLM_PROVIDER_CALL_FAILED to ErrorCode.LLM_CALL_FAILED
        )
    }
}
